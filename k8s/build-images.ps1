param(
    [switch]$SkipMaven,
    [switch]$SkipFrontends,
    [switch]$SkipCanalAdapter,
    [string]$ApiHost = 'http://api.localhost',
    [string]$PortalSiteUrl = 'http://portal.localhost',
    [string]$AdminProject,
    [string]$PortalProject
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$composeFile = Join-Path $repoRoot 'docker/docker-compose.yaml'
$mavenImage = 'maven:3.9-eclipse-temurin-25'

function Ensure-MirroredImage {
    param(
        [Parameter(Mandatory = $true)][string]$Target,
        [Parameter(Mandatory = $true)][string]$Mirror
    )

    & docker image inspect $Target *> $null
    if ($LASTEXITCODE -eq 0) {
        return
    }

    & docker pull $Mirror
    if ($LASTEXITCODE -ne 0) {
        & docker pull $Target
        if ($LASTEXITCODE -ne 0) {
            throw "Unable to pull $Target"
        }
        return
    }

    & docker tag $Mirror $Target
    if ($LASTEXITCODE -ne 0) {
        throw "Unable to tag $Target"
    }
}

$services = @(
    'tj-gateway',
    'tj-auth',
    'tj-user',
    'tj-course',
    'tj-data',
    'tj-exam',
    'tj-learning',
    'tj-media',
    'tj-message',
    'tj-pay',
    'tj-trade',
    'tj-search',
    'tj-remark',
    'tj-promotion',
    'tj-aigc',
    # Seata 2.5 运行镜像需要额外加入 MySQL JDBC 驱动，Dockerfile 位于 docker/seata。
    'tj-seata-server'
)

if ([string]::IsNullOrWhiteSpace($AdminProject)) {
    $AdminProject = Join-Path $repoRoot 'TJ_Project_Admin'
}
if ([string]::IsNullOrWhiteSpace($PortalProject)) {
    $PortalProject = Join-Path $repoRoot 'TJ_Project_Protal'
}

Push-Location $repoRoot
try {
    if (-not $SkipMaven) {
        Ensure-MirroredImage $mavenImage 'docker.1panel.live/library/maven:3.9-eclipse-temurin-25'
        $mavenRepo = Join-Path $env:USERPROFILE '.m2'
        New-Item -ItemType Directory -Force $mavenRepo | Out-Null
        & docker run --rm `
            -v "${repoRoot}:/workspace" `
            -v "${mavenRepo}:/root/.m2" `
            -w /workspace `
            $mavenImage `
            mvn -B -DskipTests package
        if ($LASTEXITCODE -ne 0) {
            throw "Maven package failed with exit code $LASTEXITCODE"
        }
    }

    Ensure-MirroredImage 'eclipse-temurin:25-jre' 'docker.1panel.live/library/eclipse-temurin:25-jre'
    Ensure-MirroredImage 'eclipse-temurin:25-jdk' 'docker.1panel.live/library/eclipse-temurin:25-jdk'
    Ensure-MirroredImage 'eclipse-temurin:8-jre' 'docker.1panel.live/library/eclipse-temurin:8-jre'
    Ensure-MirroredImage 'node:24-bookworm' 'docker.1panel.live/library/node:24-bookworm'
    Ensure-MirroredImage 'node:24-bookworm-slim' 'docker.m.daocloud.io/library/node:24-bookworm-slim'
    Ensure-MirroredImage 'nginx:1.27-alpine' 'docker.1panel.live/library/nginx:1.27-alpine'
    Ensure-MirroredImage 'docker/dockerfile:1' 'docker.m.daocloud.io/docker/dockerfile:1'

    & docker compose -f $composeFile build @services
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Compose build failed with exit code $LASTEXITCODE"
    }

    & docker build -f docker/Dockerfile.elasticsearch -t tj/tj-elasticsearch:dev docker
    if ($LASTEXITCODE -ne 0) {
        throw "Elasticsearch image build failed with exit code $LASTEXITCODE"
    }

    & docker build -f docker/Dockerfile.mp-api -t tj/tj-mp-api:dev TJ_Project_Mp_Api
    if ($LASTEXITCODE -ne 0) {
        throw "MP API image build failed with exit code $LASTEXITCODE"
    }

    if (-not $SkipCanalAdapter) {
        $adapterRoot = Join-Path $repoRoot 'docker/canal-adapter'
        $adapterArchive = Join-Path $adapterRoot 'canal.adapter-1.1.7.tar.gz'
        $adapterRelease = Join-Path $adapterRoot 'release'

        if (-not (Test-Path (Join-Path $adapterRelease 'lib/client-adapter.launcher-1.1.7.jar'))) {
            if (-not (Test-Path $adapterArchive)) {
                & curl.exe --ssl-no-revoke -L --fail --output $adapterArchive `
                    'https://github.com/alibaba/canal/releases/download/canal-1.1.7/canal.adapter-1.1.7.tar.gz'
                if ($LASTEXITCODE -ne 0) {
                    throw "Canal Adapter download failed with exit code $LASTEXITCODE"
                }
            }

            New-Item -ItemType Directory -Force $adapterRelease | Out-Null
            & tar -xzf $adapterArchive -C $adapterRelease
            if ($LASTEXITCODE -ne 0) {
                throw "Canal Adapter extraction failed with exit code $LASTEXITCODE"
            }
        }

        & docker build -f docker/canal-adapter/Dockerfile -t tj/tj-canal-adapter:dev docker/canal-adapter
        if ($LASTEXITCODE -ne 0) {
            throw "Canal Adapter image build failed with exit code $LASTEXITCODE"
        }
    }

    if (-not $SkipFrontends) {
        $adminDockerfile = Join-Path $AdminProject 'Dockerfile'
        $portalDockerfile = Join-Path $PortalProject 'Dockerfile'
        if (-not (Test-Path $adminDockerfile)) {
            throw "Admin project not found: $AdminProject"
        }
        if (-not (Test-Path $portalDockerfile)) {
            throw "Portal project not found: $PortalProject"
        }

        & docker build `
            --build-arg "VITE_API_HOST=$ApiHost" `
            -t tj/tj-admin:dev `
            $AdminProject
        if ($LASTEXITCODE -ne 0) {
            throw "Admin image build failed with exit code $LASTEXITCODE"
        }

        & docker build `
            --build-arg "VITE_API_HOST=$ApiHost" `
            --build-arg "VITE_SITE_URL=$PortalSiteUrl" `
            -t tj/tj-portal:dev `
            $PortalProject
        if ($LASTEXITCODE -ne 0) {
            throw "Portal image build failed with exit code $LASTEXITCODE"
        }
    }
}
finally {
    Pop-Location
}

Write-Host 'All application, frontend and custom middleware images are ready.'
Write-Host 'Docker Desktop Kubernetes may require import-images.ps1 before deployment.'
