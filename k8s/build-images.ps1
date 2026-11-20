[CmdletBinding()]
param(
    [switch]$SkipMaven,
    [switch]$SkipFrontends,
    [switch]$SkipCanalAdapter,
    [string]$ApiHost,
    [string]$PortalSiteUrl,
    [string]$ImageRepository,
    [string]$ImageTag,
    [string]$SeataImageTag,
    [string]$AdminProject,
    [string]$PortalProject,
    [string]$MpApiProject
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repoRoot 'docker/docker-compose.yaml'
$compose = @('compose', '-f', $composeFile)
$overrides = @{
    TJ_API_HOST = $ApiHost
    TJ_PORTAL_SITE_URL = $PortalSiteUrl
    TJ_IMAGE_REPOSITORY = $ImageRepository
    TJ_IMAGE_TAG = $ImageTag
    TJ_SEATA_IMAGE_TAG = $SeataImageTag
    TJ_MP_API_DOCKERFILE = Join-Path $repoRoot 'docker/Dockerfile.mp-api'
}
if ($AdminProject) { $overrides.TJ_ADMIN_PROJECT = (Resolve-Path -LiteralPath $AdminProject).Path }
if ($PortalProject) { $overrides.TJ_PORTAL_PROJECT = (Resolve-Path -LiteralPath $PortalProject).Path }
if ($MpApiProject) { $overrides.TJ_MP_API_PROJECT = (Resolve-Path -LiteralPath $MpApiProject).Path }

$previousEnvironment = @{}
Push-Location $repoRoot
try {
    foreach ($entry in $overrides.GetEnumerator()) {
        if (-not [string]::IsNullOrWhiteSpace($entry.Value)) {
            $previousEnvironment[$entry.Key] = [Environment]::GetEnvironmentVariable($entry.Key)
            [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value)
        }
    }

    $services = & docker @compose config --services
    if ($LASTEXITCODE -ne 0) {
        throw "Compose build catalog validation failed with exit code $LASTEXITCODE"
    }
    $services = @($services | Where-Object {
        (-not $SkipFrontends -or $_ -notin @('tj-admin', 'tj-portal')) -and
        (-not $SkipCanalAdapter -or $_ -ne 'tj-canal-adapter')
    })

    if (-not $SkipMaven) {
        & mvn -B -DskipTests package
        if ($LASTEXITCODE -ne 0) {
            throw "Maven package failed with exit code $LASTEXITCODE"
        }
    }

    & docker @compose build @services
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose build failed with exit code $LASTEXITCODE"
    }
}
finally {
    foreach ($entry in $previousEnvironment.GetEnumerator()) {
        [Environment]::SetEnvironmentVariable($entry.Key, $entry.Value)
    }
    Pop-Location
}

Write-Host 'Kubernetes images built. Import them into your local cluster or push them to its registry.'
