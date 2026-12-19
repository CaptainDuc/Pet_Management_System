# Explicit opt-in for the local PetCare Compose project only.
param([switch]$Apply)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
Push-Location $root
try {
    $endpoint = docker context inspect --format '{{.Endpoints.docker.Host}}'
    if ($LASTEXITCODE -or $env:DOCKER_HOST -or $endpoint -notmatch '^(npipe:|unix:)') { throw 'Expected local Docker Desktop or Unix socket' }
    $id = docker compose ps -q backend-postgres
    if (!$id -or $LASTEXITCODE) { throw 'Local backend-postgres is not running' }
    $labels = docker inspect $id --format '{{json .Config.Labels}}' | ConvertFrom-Json
    if ($labels.'com.docker.compose.project.working_dir' -ne $root) { throw 'Different Compose project' }
    $db = docker exec $id printenv POSTGRES_DB
    $user = docker exec $id printenv POSTGRES_USER
    if ($db -ne 'petcare' -or $user -ne 'petcare') { throw 'Expected default PetCare development database' }
    Write-Output "Local target $root / backend-postgres / $db. Development prices and durations."
    if (!$Apply) { Write-Output 'Preview only. Pass -Apply to install 8 services and 7 packages.'; return }
    $OutputEncoding = [System.Text.UTF8Encoding]::new($false)
    Get-Content -LiteralPath infrastructure/postgres/seed_catalog_dev.sql -Encoding UTF8 -Raw |
        docker exec -i -e 'PGOPTIONS=-c petcare.catalog_dev=on' $id psql -h /var/run/postgresql -X -v ON_ERROR_STOP=1 -U $user -d $db
    if ($LASTEXITCODE) { throw 'Catalog seed failed' }
} finally { Pop-Location }
