param(
    [switch]$SkipTests
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = Split-Path -Parent $PSScriptRoot
$targetDir = Join-Path $repoRoot "target"

if (-not (Test-Path $targetDir)) {
    New-Item -Path $targetDir -ItemType Directory | Out-Null
}

$targetPrefix = (Resolve-Path $targetDir).Path
$jarPattern = [regex]::Escape($targetPrefix) + ".*\\.jar"

$javaProcs = @()
try {
    $javaProcs = @(Get-CimInstance Win32_Process -Filter "Name = 'java.exe' OR Name = 'javaw.exe'" |
            Where-Object { $_.CommandLine -match $jarPattern })
} catch {
    $javaProcs = @()
}

foreach ($proc in $javaProcs) {
    if ($proc.ProcessId -le 0) {
        continue
    }
    Write-Host ("[package-safe] stopping PID {0} holding target JAR..." -f $proc.ProcessId)
    Stop-Process -Id $proc.ProcessId -Force -ErrorAction SilentlyContinue
}

$args = @("-q")
if ($SkipTests) {
    $args += "-DskipTests"
}
$args += "package"

Push-Location $repoRoot
try {
    Write-Host ("[package-safe] running: .\\mvnw.cmd {0}" -f ($args -join " "))
    & .\mvnw.cmd @args
    if ($LASTEXITCODE -ne 0) {
        throw ("mvn package failed with code {0}" -f $LASTEXITCODE)
    }
} finally {
    Pop-Location
}

Write-Host "[package-safe] package finished."
Write-Host "[package-safe] tip: for local dev use .\\mvnw.cmd spring-boot:run to avoid locking packaged JARs."
