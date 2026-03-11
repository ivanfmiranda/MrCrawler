$ErrorActionPreference = "Stop"

param(
    [string]$PgUri = "",
    [string]$OutputRoot = "ops/backups"
)

$scriptRoot = Split-Path -Parent $MyInvocation.MyCommand.Path
$postgresOut = Join-Path $OutputRoot "postgres"
$storageOut = Join-Path $OutputRoot "storage"

$postgresResult = & (Join-Path $scriptRoot "backup-postgres.ps1") -PgUri $PgUri -BackupDir $postgresOut
$storageResult = & (Join-Path $scriptRoot "backup-storage.ps1") -BackupDir $storageOut

[PSCustomObject]@{
    createdAt = (Get-Date).ToString("o")
    postgres = ($postgresResult | ConvertFrom-Json)
    storage = ($storageResult | ConvertFrom-Json)
} | ConvertTo-Json -Depth 6
