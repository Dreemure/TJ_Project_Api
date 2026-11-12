param(
    [int]$NacosPort = 8848
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$dockerRoot = Join-Path $repoRoot 'docker'

Push-Location $dockerRoot
try {
    Write-Host '==> Compose 容器状态'
    & docker compose ps
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose ps 失败，退出码 $LASTEXITCODE。"
    }
} finally {
    Pop-Location
}

Write-Host '==> Nacos 健康状态'
$health = Invoke-RestMethod -Method Get -Uri "http://127.0.0.1:$NacosPort/nacos/v1/ns/operator/metrics" -TimeoutSec 10
if ($health.status -ne 'UP') {
    throw "Nacos 尚未就绪，返回状态：$($health.status)。"
}

Write-Host '==> Seata 注册状态'
$login = Invoke-RestMethod -Method Post `
    -Uri "http://127.0.0.1:$NacosPort/nacos/v1/auth/login" `
    -ContentType 'application/x-www-form-urlencoded' `
    -Body 'username=nacos&password=nacos' `
    -TimeoutSec 10
$token = $login.accessToken
$service = Invoke-RestMethod -Method Get `
    -Uri "http://127.0.0.1:$NacosPort/nacos/v1/ns/instance/list?serviceName=seata-server&groupName=SEATA_GROUP&accessToken=$token" `
    -TimeoutSec 10
$healthy = @($service.hosts | Where-Object { $_.healthy -and $_.enabled })
if ($healthy.Count -eq 0) {
    throw 'Nacos 中没有健康的 Seata Server 实例。'
}

Write-Host "Seata 健康实例数量：$($healthy.Count)"
Write-Host '本地 Docker 基础设施检查通过。'
