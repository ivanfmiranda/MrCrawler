$ErrorActionPreference = "Stop"

$OutFile = "vehicles-br.jsonl"

$MaxBrands = 9999
$MaxModelsPerBrand = 9999
$MaxYearsPerModel = 9999
$SleepMs = 80

function Invoke-Json($Url) {
  Invoke-RestMethod -Uri $Url -Method GET -Headers @{ "Accept" = "application/json" }
}

function Write-JsonlLine($Obj, $Path) {
  ($Obj | ConvertTo-Json -Compress -Depth 20) | Add-Content -Encoding utf8 $Path
}

# limpa
if (Test-Path $OutFile) { Remove-Item $OutFile -Force }
New-Item -Path $OutFile -ItemType File | Out-Null

Write-Host "Baixando marcas..."
$brands = Invoke-Json "https://fipe.parallelum.com.br/api/v2/cars/brands"
$brands = $brands | Select-Object -First $MaxBrands

$ts = (Get-Date).ToString("o")
$written = 0

foreach ($b in $brands) {
  $brandId = $b.code
  $brandName = $b.name

  Start-Sleep -Milliseconds $SleepMs
  Write-Host "Marca: $brandName ($brandId) - modelos..."

  $modelsResp = Invoke-Json "https://fipe.parallelum.com.br/api/v2/cars/brands/$brandId/models"

  # Robustez: às vezes vem {models: [...], years: [...]}, às vezes pode variar
  $models = $null
  if ($modelsResp -and $modelsResp.PSObject.Properties.Name -contains "models") {
    $models = $modelsResp.models
  } elseif ($modelsResp -is [System.Collections.IEnumerable]) {
    $models = $modelsResp
  } else {
    $models = @()
  }

  $models = $models | Select-Object -First $MaxModelsPerBrand

  foreach ($m in $models) {
    $modelId = $m.code
    $modelName = $m.name

    Start-Sleep -Milliseconds $SleepMs
    Write-Host "  Modelo: $modelName ($modelId) - anos..."

    $years = Invoke-Json "https://fipe.parallelum.com.br/api/v2/cars/brands/$brandId/models/$modelId/years"
    if (-not $years) { continue }

    $years = $years | Select-Object -First $MaxYearsPerModel

    foreach ($y in $years) {
      $yearCode = $y.code
      $yearName = $y.name

      $row = [ordered]@{
        id = [guid]::NewGuid().ToString()
        kind = "vehicle"
        source = "fipe.parallelum"
        brandId = $brandId
        brand = $brandName
        modelId = $modelId
        model = $modelName
        yearCode = $yearCode
        yearLabel = $yearName
        ts = $ts
      }

      Write-JsonlLine $row $OutFile
      $written++
    }
  }
}

Write-Host "`nOK. Gerado: $OutFile"
Write-Host "Linhas escritas: $written"
