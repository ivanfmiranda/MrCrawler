$ErrorActionPreference = "Stop"

param(
    [string]$RawDir = "",
    [string]$ExportDir = "",
    [string]$BackupDir = "ops/backups/storage",
    [string]$FilePrefix = "storage"
)

function Resolve-OrDefaultPath {
    param([string]$Value, [string]$DefaultValue)
    if ($Value -and $Value.Trim().Length -gt 0) {
        return $Value.Trim()
    }
    return $DefaultValue
}

$resolvedRawDir = Resolve-OrDefaultPath -Value $RawDir -DefaultValue (Resolve-OrDefaultPath -Value $env:CRAWLER_RAW_STORAGE_DIR -DefaultValue "raw-pages")
$resolvedExportDir = Resolve-OrDefaultPath -Value $ExportDir -DefaultValue (Resolve-OrDefaultPath -Value $env:CRAWLER_EXPORT_DIR -DefaultValue "exports")

New-Item -ItemType Directory -Path $BackupDir -Force | Out-Null
$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"

$archives = @()

if (Test-Path $resolvedRawDir) {
    $rawZip = Join-Path $BackupDir "$FilePrefix-raw-$timestamp.zip"
    Compress-Archive -Path $resolvedRawDir -DestinationPath $rawZip -CompressionLevel Optimal -Force
    $archives += [PSCustomObject]@{
        type = "raw"
        file = (Resolve-Path $rawZip).Path
        sha256 = (Get-FileHash -Path $rawZip -Algorithm SHA256).Hash
    }
}

if (Test-Path $resolvedExportDir) {
    $exportZip = Join-Path $BackupDir "$FilePrefix-export-$timestamp.zip"
    Compress-Archive -Path $resolvedExportDir -DestinationPath $exportZip -CompressionLevel Optimal -Force
    $archives += [PSCustomObject]@{
        type = "export"
        file = (Resolve-Path $exportZip).Path
        sha256 = (Get-FileHash -Path $exportZip -Algorithm SHA256).Hash
    }
}

if ($archives.Count -eq 0) {
    throw "Nenhum diretorio encontrado para backup (raw/export)."
}

$manifestPath = Join-Path $BackupDir "$FilePrefix-manifest-$timestamp.json"
[PSCustomObject]@{
    kind = "storage"
    createdAt = (Get-Date).ToString("o")
    archives = $archives
} | ConvertTo-Json -Depth 5 | Set-Content -Path $manifestPath -Encoding UTF8

Get-Content -Path $manifestPath -Raw
