param(
    [switch]$All,
    [switch]$Build,
    [switch]$Secure,
    [switch]$MtlsVerify,
    [string[]]$Services
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$dockerRoot = Join-Path $repoRoot 'docker'

if ($MtlsVerify -and -not $Secure) {
    throw '-MtlsVerify 需要同时启用 -Secure。'
}

$composeFiles = @(
    (Join-Path $dockerRoot 'docker-compose.yaml')
)
if ($Secure) {
    $composeFiles += Join-Path $dockerRoot 'docker-compose.secure.yaml'
}
if ($MtlsVerify) {
    $composeFiles += Join-Path $dockerRoot 'docker-compose.mtls-verify.yaml'
}

$composeArgs = [System.Collections.Generic.List[string]]::new()
foreach ($file in $composeFiles) {
    $composeArgs.Add('-f')
    $composeArgs.Add($file)
}
$composeArgs.Add('up')
$composeArgs.Add('-d')
if ($Build) {
    $composeArgs.Add('--build')
}

if ($All) {
    Write-Host '==> 启动 Docker Compose 全部服务'
} else {
    if ($Services -and $Services.Count -gt 0) {
        $localServices = $Services
    } else {
        $localServices = @(
            'tj-mysql',
            'powerjob-mysql',
            'tj-redis',
            'tj-mp-redis',
            'tj-elasticsearch',
            'tj-es-init',
            'tj-rabbitmq',
            'tj-canal',
            'tj-canal-adapter',
            'tj-nacos',
            'tj-nacos-init',
            'tj-seata-server',
            'tj-powerjob',
            'tj-sentinel'
        )
    }
    Write-Host "==> 启动本地测试基础设施：$($localServices -join ', ')"
    foreach ($service in $localServices) {
        $composeArgs.Add($service)
    }
}

Push-Location $dockerRoot
try {
    & docker compose @composeArgs
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose up 失败，退出码 $LASTEXITCODE。"
    }
} finally {
    Pop-Location
}

Write-Host '本地 Docker 环境启动命令已完成。可运行 validate-local.ps1 检查健康状态。'
