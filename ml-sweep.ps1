param(
  [Parameter(Mandatory=$true)]
  [string]$CategoryId,

  [string]$SiteId = "MLB",

  [ValidateRange(1,50)]
  [int]$Limit = 50,

  [int]$MaxItems = 0,

  [string]$OutDir = "ml-sweep",

  [string]$AccessToken = "",

  [int]$DelayMs = 350,

  [ValidateRange(1,16)]
  [int]$ItemParallel = 6
)

$ErrorActionPreference = "Stop"
$base = "https://api.mercadolibre.com"

$root  = Join-Path $OutDir "$SiteId-$CategoryId"
New-Item -ItemType Directory -Force -Path $root | Out-Null

$rawSearchDir = Join-Path $root "raw\search"
$rawItemsDir  = Join-Path $root "raw\items"
New-Item -ItemType Directory -Force -Path $rawSearchDir | Out-Null
New-Item -ItemType Directory -Force -Path $rawItemsDir  | Out-Null

$statePath = Join-Path $root "state.json"

function Write-State($state) {
  $state | ConvertTo-Json -Depth 20 | Set-Content -Encoding UTF8 $statePath
}

function Read-State() {
  if (Test-Path $statePath) {
    return Get-Content $statePath -Raw | ConvertFrom-Json
  }
  return [pscustomobject]@{
    site_id = $SiteId
    category_id = $CategoryId
    limit = $Limit
    offset = 0
    total = $null
    downloaded_items = 0
    seen_item_ids = @{}
    started_at = (Get-Date).ToString("o")
    last_update = (Get-Date).ToString("o")
  }
}

function New-Headers {
  $h = @{ "Accept"="application/json" }
  if ($AccessToken -and $AccessToken.Trim().Length -gt 0) {
    $h["Authorization"] = "Bearer $AccessToken"
  }
  return $h
}

function Invoke-MLJson {
  param(
    [Parameter(Mandatory=$true)][string]$Url,
    [int]$MaxRetries = 10
  )
  $headers = New-Headers
  $attempt = 0
  while ($true) {
    try {
      $attempt++
      $resp = Invoke-WebRequest -Uri $Url -Headers $headers -Method GET -TimeoutSec 60
      Start-Sleep -Milliseconds $DelayMs
      return ($resp.Content | ConvertFrom-Json)
    } catch {
      $status = $null
      try { $status = $_.Exception.Response.StatusCode.value__ } catch {}
      $isRetry = ($status -eq 429 -or ($status -ge 500 -and $status -lt 600) -or $status -eq 0)
      if (-not $isRetry -or $attempt -ge $MaxRetries) { throw }

      $sleep = [Math]::Min(60000, [int](500 * [Math]::Pow(2, $attempt-1))) + (Get-Random -Minimum 0 -Maximum 500)
      Write-Host "WARN: $status em $Url. Retry $attempt/$MaxRetries em ${sleep}ms..."
      Start-Sleep -Milliseconds $sleep
    }
  }
}

function Save-JsonFile($path, $obj) {
  $obj | ConvertTo-Json -Depth 30 | Set-Content -Encoding UTF8 $path
}

# ---- MAIN ----
$state = Read-State
Write-Host "STATE: offset=$($state.offset) total=$($state.total) downloaded=$($state.downloaded_items)"
Write-Host "OUT  : $root"

while ($true) {
  if ($MaxItems -gt 0 -and $state.downloaded_items -ge $MaxItems) {
    Write-Host "DONE: atingiu MaxItems=$MaxItems"
    break
  }

  $offset = [int]$state.offset
  $searchUrl = "$base/sites/$SiteId/search?category=$CategoryId&limit=$Limit&offset=$offset"
  Write-Host "SEARCH: offset=$offset -> $searchUrl"

  $search = Invoke-MLJson -Url $searchUrl
  if (-not $search) { break }

  $searchPath = Join-Path $rawSearchDir ("search_offset_{0}.json" -f $offset)
  Save-JsonFile $searchPath $search

  if ($null -eq $state.total) { $state.total = [int]$search.paging.total }

  $results = @($search.results)
  if ($results.Count -eq 0) {
    Write-Host "DONE: sem mais resultados (offset=$offset)"
    break
  }

  $pageIds = @()
  foreach ($r in $results) {
    if ($r.id) {
      if (-not $state.seen_item_ids.ContainsKey($r.id)) {
        $state.seen_item_ids[$r.id] = $true
        $pageIds += $r.id
      }
    }
  }

  if ($pageIds.Count -gt 0) {
    Write-Host "ITEMS: novos ids na página = $($pageIds.Count) (paralelo=$ItemParallel)"

    $pageIds | ForEach-Object -Parallel {
      param($itemId, $base, $rawItemsDir, $DelayMs, $AccessToken)

      function New-HeadersLocal($AccessToken) {
        $h = @{ "Accept"="application/json" }
        if ($AccessToken -and $AccessToken.Trim().Length -gt 0) {
          $h["Authorization"] = "Bearer $AccessToken"
        }
        return $h
      }

      function Get-JsonWithRetry($url, $headers, $DelayMs) {
        $attempt = 0
        while ($true) {
          try {
            $attempt++
            $resp = Invoke-WebRequest -Uri $url -Headers $headers -Method GET -TimeoutSec 60
            Start-Sleep -Milliseconds $DelayMs
            return ($resp.Content | ConvertFrom-Json)
          } catch {
            $status = $null
            try { $status = $_.Exception.Response.StatusCode.value__ } catch {}
            $isRetry = ($status -eq 429 -or ($status -ge 500 -and $status -lt 600) -or $status -eq 0)
            if (-not $isRetry -or $attempt -ge 10) { throw }
            $sleep = [Math]::Min(60000, [int](500 * [Math]::Pow(2, $attempt-1))) + (Get-Random -Minimum 0 -Maximum 500)
            Write-Host "WARN: item $itemId status=$status retry $attempt em ${sleep}ms"
            Start-Sleep -Milliseconds $sleep
          }
        }
      }

      $headers = New-HeadersLocal $AccessToken
      $itemUrl = "$base/items/$itemId?include_attributes=all"
      $item = Get-JsonWithRetry $itemUrl $headers $DelayMs

      $outPath = Join-Path $rawItemsDir ("{0}.json" -f $itemId)
      $item | ConvertTo-Json -Depth 30 | Set-Content -Encoding UTF8 $outPath
    } -ThrottleLimit $ItemParallel -ArgumentList $base, $rawItemsDir, $DelayMs, $AccessToken

    $state.downloaded_items = [int]$state.downloaded_items + $pageIds.Count
  } else {
    Write-Host "INFO: página sem ids novos (tudo repetido)."
  }

  $state.offset = $offset + $Limit
  $state.last_update = (Get-Date).ToString("o")
  Write-State $state

  if ($state.total -ne $null -and [int]$state.offset -ge [int]$state.total) {
    Write-Host "DONE: offset >= total ($($state.offset) >= $($state.total))"
    break
  }
}

Write-Host "`nOK. Saída em: $root"
Write-Host "Search RAW: $rawSearchDir"
Write-Host "Items RAW : $rawItemsDir"
Write-Host "State     : $statePath"
