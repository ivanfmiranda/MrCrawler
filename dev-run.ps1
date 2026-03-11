param(
    [int]$EnginePort = 8080,
    [string]$EngineProfile = "engine-a",
    [int]$ConsumerPort = 8082,
    [string]$ConsumerProfile = "",
    [int]$SmokePort = 8083,
    [switch]$Smoke,
    [switch]$Stop,
    [switch]$AutoFallbackH2,
    [switch]$NoBuild,
    [int[]]$KillPorts
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

function Write-Log {
    param(
        [string]$Prefix,
        [string]$Message
    )
    Write-Host ("{0} {1}" -f $Prefix, $Message)
}

function Get-ListeningPids {
    param([int]$Port)
    return @(Get-NetTCPConnection -LocalPort $Port -ErrorAction SilentlyContinue |
            Where-Object { $_.State -eq "Listen" -and $_.OwningProcess -gt 0 } |
            Select-Object -ExpandProperty OwningProcess -Unique)
}

function Stop-ByPort {
    param([int]$Port)

    $pids = @(Get-ListeningPids -Port $Port)
    if ($pids.Count -eq 0) {
        Write-Log "[KILL]" ("Port {0}: no listening process." -f $Port)
        return
    }

    foreach ($procId in $pids) {
        Write-Log "[KILL]" ("Port {0}: stopping PID {1}..." -f $Port, $procId)
        try {
            Stop-Process -Id $procId -Force -ErrorAction Stop
        } catch {
            throw ("[FAIL] Could not stop PID {0} on port {1}. {2}" -f $procId, $Port, $_.Exception.Message)
        }
    }

    Start-Sleep -Milliseconds 400
    $remaining = @(Get-ListeningPids -Port $Port)
    if ($remaining.Count -gt 0) {
        throw ("[FAIL] Port {0} still occupied after kill attempt. Remaining PID(s): {1}" -f $Port, ($remaining -join ", "))
    }
    Write-Log "[OK]" ("Port {0}: released." -f $Port)
}

function Wait-HttpOk {
    param(
        [Parameter(Mandatory = $true)][string]$Url,
        [int]$TimeoutSeconds = 30
    )

    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    do {
        try {
            $response = Invoke-WebRequest -Uri $Url -UseBasicParsing -Method Get -TimeoutSec 5
            if ($response.StatusCode -eq 200) {
                return $true
            }
        } catch {
            # keep polling
        }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $deadline)

    return $false
}

function Find-LatestJar {
    $jar = Get-ChildItem -Path ".\target\*.jar" -File -ErrorAction SilentlyContinue |
            Sort-Object LastWriteTime -Descending |
            Select-Object -First 1
    if ($null -eq $jar) {
        throw "[FAIL] No JAR found under .\target. Run build first."
    }
    return $jar
}

function Start-Engine {
    param(
        [int]$Port,
        [string]$Profile
    )
    $jar = Find-LatestJar
    $args = "-jar `"$($jar.FullName)`" --server.port=$Port --spring.profiles.active=$Profile"
    Write-Log "[ENGINE]" ("Starting engine on port {0} (profile={1})..." -f $Port, $Profile)
    $proc = Start-Process -FilePath "java" -ArgumentList $args -PassThru -WorkingDirectory $script:RepoRoot
    Write-Log "[ENGINE]" ("Launcher PID: {0}" -f $proc.Id)
    return $proc
}

function Start-Consumer {
    param(
        [int]$Port,
        [string]$Profile
    )
    $runArgs = "--server.port=$Port"
    if (-not [string]::IsNullOrWhiteSpace($Profile)) {
        $runArgs += " --spring.profiles.active=$($Profile.Trim())"
    }
    $consumerDir = Join-Path $script:RepoRoot "catalog-consumer"
    $args = "-q -DskipTests spring-boot:run `"-Dspring-boot.run.arguments=$runArgs`""
    Write-Log "[CONSUMER]" ("Starting consumer on port {0} (profile={1})..." -f $Port, ($(if ([string]::IsNullOrWhiteSpace($Profile)) { "default" } else { $Profile })))
    $proc = Start-Process -FilePath ".\mvnw.cmd" -ArgumentList $args -PassThru -WorkingDirectory $consumerDir
    Write-Log "[CONSUMER]" ("Launcher PID: {0}" -f $proc.Id)
    return $proc
}

$script:RepoRoot = Split-Path -Parent $PSCommandPath
$script:RunDir = Join-Path $script:RepoRoot ".run"
if (-not (Test-Path $script:RunDir)) {
    New-Item -ItemType Directory -Path $script:RunDir | Out-Null
}
Push-Location $script:RepoRoot

$engineProc = $null
$consumerProc = $null

function Save-PidFile {
    param(
        [string]$Name,
        [int[]]$ProcessId
    )
    $path = Join-Path $script:RunDir "$Name.pid"
    $values = @($ProcessId | Where-Object { $_ -gt 0 } | Select-Object -Unique)
    if ($values.Count -eq 0) {
        Remove-Item $path -Force -ErrorAction SilentlyContinue
        return
    }
    Set-Content -Path $path -Value ($values -join ",")
}

function Stop-FromPidFile {
    param([string]$Name)

    $path = Join-Path $script:RunDir "$Name.pid"
    if (Test-Path $path) {
        $raw = Get-Content -Path $path -ErrorAction SilentlyContinue
        $value = if ($raw -is [array]) { [string]$raw[0] } else { [string]$raw }
        $tokens = @($value -split "," | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" } | Select-Object -Unique)
        foreach ($token in $tokens) {
            [int]$processId = 0
            [void][int]::TryParse($token, [ref]$processId)
            if ($processId -gt 0 -and (Get-Process -Id $processId -ErrorAction SilentlyContinue)) {
                Write-Log "[STOP]" ("Stopping {0} (PID {1})..." -f $Name, $processId)
                Stop-Process -Id $processId -Force
            }
        }
        Remove-Item $path -Force -ErrorAction SilentlyContinue
    }
}

try {
    if ($Stop) {
        Stop-FromPidFile -Name "engine"
        Stop-FromPidFile -Name "consumer"
        Write-Log "[OK]" "Stopped managed processes."
        return
    }

    $killPortsExplicit = $PSBoundParameters.ContainsKey("KillPorts")
    if (-not $killPortsExplicit) {
        $KillPorts = @($EnginePort, $ConsumerPort, $SmokePort)
    }

    if ($Smoke) {
        $portsToKill = if ($killPortsExplicit) {
            @($KillPorts | Select-Object -Unique)
        } else {
            @($SmokePort)
        }
    } else {
        $portsToKill = if ($killPortsExplicit) {
            @($KillPorts | Select-Object -Unique)
        } else {
            @($EnginePort, $ConsumerPort)
        }
    }

    foreach ($port in $portsToKill) {
        Stop-ByPort -Port $port
    }

    if (-not $NoBuild) {
        Write-Log "[BUILD]" "Running root package (skip tests)..."
        & .\mvnw.cmd -q -DskipTests package
        if ($LASTEXITCODE -ne 0) {
            throw "[FAIL] Root build failed."
        }
        Write-Log "[OK]" "Build completed."
    } else {
        Write-Log "[BUILD]" "Skipping build due to -NoBuild."
    }

    if ($Smoke) {
        $engineProc = Start-Engine -Port $SmokePort -Profile $EngineProfile
        Save-PidFile -Name "engine" -ProcessId $engineProc.Id
        $smokeUrl = "http://localhost:$SmokePort/admin"
        Write-Log "[CHECK]" ("Waiting for {0}" -f $smokeUrl)
        if (-not (Wait-HttpOk -Url $smokeUrl -TimeoutSeconds 45)) {
            throw ("[FAIL] Smoke validation failed: {0} did not return HTTP 200 within timeout." -f $smokeUrl)
        }
        Write-Log "[OK]" ("Smoke validation passed: {0}" -f $smokeUrl)
        return
    }

    $engineProc = Start-Engine -Port $EnginePort -Profile $EngineProfile
    Save-PidFile -Name "engine" -ProcessId $engineProc.Id
    $consumerProc = Start-Consumer -Port $ConsumerPort -Profile $ConsumerProfile
    Save-PidFile -Name "consumer" -ProcessId $consumerProc.Id

    $engineAdminUrl = "http://localhost:$EnginePort/admin"
    $consumerHealthUrl = "http://localhost:$ConsumerPort/actuator/health"
    $consumerHomeUrl = "http://localhost:$ConsumerPort/"

    Write-Log "[CHECK]" ("Waiting for {0}" -f $engineAdminUrl)
    if (-not (Wait-HttpOk -Url $engineAdminUrl -TimeoutSeconds 45)) {
        if ($engineProc -and -not (Get-Process -Id $engineProc.Id -ErrorAction SilentlyContinue)) {
            throw ("[FAIL] Engine process exited before becoming ready. Check profile/config/logs (port={0}, profile={1})." -f $EnginePort, $EngineProfile)
        }
        throw ("[FAIL] Engine check failed: {0} did not return HTTP 200 within timeout." -f $engineAdminUrl)
    }
    Write-Log "[OK]" ("Engine admin is up: {0}" -f $engineAdminUrl)

    Write-Log "[CHECK]" ("Waiting for {0}" -f $consumerHealthUrl)
    if (-not (Wait-HttpOk -Url $consumerHealthUrl -TimeoutSeconds 90)) {
        if ($AutoFallbackH2 -and [string]::IsNullOrWhiteSpace($ConsumerProfile)) {
            Write-Log "[CONSUMER]" "Default profile failed. Retrying with h2..."
            Stop-FromPidFile -Name "consumer"
            $consumerProc = Start-Consumer -Port $ConsumerPort -Profile "h2"
            Save-PidFile -Name "consumer" -ProcessId $consumerProc.Id

            if (-not (Wait-HttpOk -Url $consumerHealthUrl -TimeoutSeconds 60)) {
                throw "[FAIL] Consumer failed even with h2 fallback."
            }

            Write-Log "[OK]" "Consumer started with h2 fallback."
        }
        else {
            throw ("[FAIL] Consumer health check failed: {0}" -f $consumerHealthUrl)
        }
    }
    Write-Log "[OK]" ("Consumer health is up: {0}" -f $consumerHealthUrl)

    Write-Log "[CHECK]" ("Waiting for {0}" -f $consumerHomeUrl)
    if (-not (Wait-HttpOk -Url $consumerHomeUrl -TimeoutSeconds 45)) {
        throw ("[FAIL] Consumer home check failed: {0} did not return HTTP 200 within timeout." -f $consumerHomeUrl)
    }
    Write-Log "[OK]" ("Consumer home is up: {0}" -f $consumerHomeUrl)

    $engineListening = @(Get-ListeningPids -Port $EnginePort)
    $consumerListening = @(Get-ListeningPids -Port $ConsumerPort)
    if ($engineListening.Count -gt 0) {
        Save-PidFile -Name "engine" -ProcessId $engineListening
    }
    if ($consumerListening.Count -gt 0) {
        Save-PidFile -Name "consumer" -ProcessId $consumerListening
    }

    Write-Host ""
    Write-Host "=== dev-run summary ==="
    Write-Host ("ENGINE_ADMIN={0}" -f $engineAdminUrl)
    Write-Host ("CONSUMER_HEALTH={0}" -f $consumerHealthUrl)
    Write-Host ("CONSUMER_HOME={0}" -f $consumerHomeUrl)
    Write-Host ("ENGINE_PID={0}" -f ($(if ($engineListening.Count -gt 0) { $engineListening -join "," } else { "n/a" })))
    Write-Host ("CONSUMER_PID={0}" -f ($(if ($consumerListening.Count -gt 0) { $consumerListening -join "," } else { "n/a" })))
    Write-Host "======================="
} catch {
    Write-Log "[FAIL]" $_.Exception.Message
    throw
} finally {
    if ($Smoke -and $engineProc) {
        Write-Log "[ENGINE]" "Stopping smoke engine..."
        if (Get-Process -Id $engineProc.Id -ErrorAction SilentlyContinue) {
            Stop-Process -Id $engineProc.Id -Force -ErrorAction SilentlyContinue
        }
        Remove-Item (Join-Path $script:RunDir "engine.pid") -Force -ErrorAction SilentlyContinue
        Start-Sleep -Milliseconds 300
        $remainingSmoke = @(Get-ListeningPids -Port $SmokePort)
        if ($remainingSmoke.Count -gt 0) {
            foreach ($procId in $remainingSmoke) {
                Stop-Process -Id $procId -Force -ErrorAction SilentlyContinue
            }
            Start-Sleep -Milliseconds 300
            $remainingSmoke = @(Get-ListeningPids -Port $SmokePort)
            if ($remainingSmoke.Count -gt 0) {
                Write-Log "[FAIL]" ("Smoke engine cleanup failed on port {0}. Remaining PID(s): {1}" -f $SmokePort, ($remainingSmoke -join ", "))
            } else {
                Write-Log "[OK]" "Smoke engine stopped."
            }
        } else {
            Write-Log "[OK]" "Smoke engine stopped."
        }
    }
    Pop-Location
}
