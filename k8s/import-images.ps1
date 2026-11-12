param(
    [string]$NodeContainer = 'desktop-control-plane',
    [switch]$IncludeIngress
)

$ErrorActionPreference = 'Stop'

$images = @(
    'tj/tj-gateway:dev',
    'tj/tj-auth:dev',
    'tj/tj-user:dev',
    'tj/tj-course:dev',
    'tj/tj-data:dev',
    'tj/tj-exam:dev',
    'tj/tj-learning:dev',
    'tj/tj-media:dev',
    'tj/tj-message:dev',
    'tj/tj-pay:dev',
    'tj/tj-trade:dev',
    'tj/tj-search:dev',
    'tj/tj-remark:dev',
    'tj/tj-promotion:dev',
    'tj/tj-aigc:dev',
    'tj/seata-server:2.5.0-mysql',
    'tj/tj-elasticsearch:dev',
    'tj/tj-mp-api:dev',
    'tj/tj-portal:dev',
    'tj/tj-admin:dev',
    'tj/tj-canal-adapter:dev'
)

if ($IncludeIngress) {
    $images += @(
        'registry.k8s.io/ingress-nginx/controller:v1.13.3',
        'registry.k8s.io/ingress-nginx/kube-webhook-certgen:v1.6.3'
    )
}

$node = & docker inspect $NodeContainer --format '{{.State.Running}}'
if ($LASTEXITCODE -ne 0 -or $node.Trim() -ne 'true') {
    throw "Node container '$NodeContainer' is not running. Use -NodeContainer for a different Docker Desktop node."
}

foreach ($image in $images) {
    & docker image inspect $image *> $null
    if ($LASTEXITCODE -ne 0) {
        throw "Image '$image' is missing. Build it or pull it before importing."
    }

    Write-Host "==> Importing $image"
    & cmd.exe /d /s /c "docker save $image | docker exec -i $NodeContainer ctr -n k8s.io images import -"
    if ($LASTEXITCODE -ne 0) {
        throw "Failed to import '$image' into '$NodeContainer'."
    }
}

Write-Host 'Kubernetes node images are ready.'
