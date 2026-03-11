$ErrorActionPreference = "Stop"

param(
    [string]$PgUri = "",
    [string]$BackupDir = "ops/backups/postgres",
    [string]$FilePrefix = "crawler"
)

function Resolve-PgUri {
    param([string]$Value)
    if ($Value -and $Value.Trim().Length -gt 0) {
        return $Value.Trim()
    }
    $jdbc = $env:CRAWLER_METADATA_JDBC_URL
    if (-not $jdbc) {
        throw "PgUri nao informado e CRAWLER_METADATA_JDBC_URL vazio."
    }
    if ($jdbc.StartsWith("jdbc:postgresql://")) {
        return $jdbc.Substring(5)
    }
    throw "Formato de URL nao suportado para backup: $jdbc"
}

if (-not (Get-Command pg_dump -ErrorAction SilentlyContinue)) {
    throw "pg_dump nao encontrado no PATH."
}

$resolvedPgUri = Resolve-PgUri -Value $PgUri
New-Item -ItemType Directory -Path $BackupDir -Force | Out-Null

$timestamp = Get-Date -Format "yyyyMMdd-HHmmss"
$dumpFile = Join-Path $BackupDir "$FilePrefix-$timestamp.dump"

if ($env:CRAWLER_METADATA_PASSWORD) {
    $env:PGPASSWORD = $env:CRAWLER_METADATA_PASSWORD
}

$args = @(
    "--dbname=$resolvedPgUri"
    "--format=custom"
    "--no-owner"
    "--no-privileges"
    "--file=$dumpFile"
)
if ($env:CRAWLER_METADATA_USERNAME) {
    $args += "--username=$($env:CRAWLER_METADATA_USERNAME)"
}

& pg_dump @args
if ($LASTEXITCODE -ne 0) {
    throw "pg_dump falhou com exit code $LASTEXITCODE."
}

$hash = (Get-FileHash -Path $dumpFile -Algorithm SHA256).Hash
[PSCustomObject]@{
    kind = "postgres"
    file = (Resolve-Path $dumpFile).Path
    sha256 = $hash
    createdAt = (Get-Date).ToString("o")
} | ConvertTo-Json -Depth 4
