param(
    [switch]$SkipBuild,
    [switch]$SkipImageImport,
    [switch]$AllowInsecure,
    [string]$NodeContainer = 'desktop-control-plane'
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

function Invoke-Kubectl {
    param([Parameter(ValueFromRemainingArguments)][string[]]$Arguments)

    & kubectl @Arguments
    if ($LASTEXITCODE -ne 0) {
        throw "kubectl $($Arguments -join ' ') failed with exit code $LASTEXITCODE"
    }
}

$nodes = & kubectl get nodes -o name 2>$null
if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace(($nodes -join ''))) {
    throw 'Kubernetes API is not available. Enable Kubernetes in Docker Desktop first.'
}

if (-not $SkipBuild) {
    & (Join-Path $PSScriptRoot 'build-images.ps1')
    if ($LASTEXITCODE -ne 0) {
        throw 'Image build failed.'
    }
}

if (-not $SkipImageImport) {
    & (Join-Path $PSScriptRoot 'import-images.ps1') -NodeContainer $NodeContainer
    if ($LASTEXITCODE -ne 0) {
        throw 'Image import failed.'
    }
}

Push-Location $repoRoot
try {
    $securitySecrets = Join-Path $PSScriptRoot 'infra/generated-security-secret.yaml'
    if (-not $AllowInsecure -and -not (Test-Path $securitySecrets)) {
        throw '缺少安全 Secret。先运行 .\k8s\generate-security-secrets.ps1；仅本地明文调试可显式加 -AllowInsecure。'
    }

    Write-Host '==> Deploying stateful middleware'
    Invoke-Kubectl apply -f (Join-Path $PSScriptRoot 'infra/namespace.yaml')
    if (Test-Path $securitySecrets) {
        Invoke-Kubectl -n tj apply -f $securitySecrets
    }
    Invoke-Kubectl apply -k (Join-Path $PSScriptRoot 'infra')

    foreach ($resource in @(
        'statefulset/tj-mysql',
        'statefulset/powerjob-mysql',
        'statefulset/tj-rabbitmq',
        'statefulset/tj-graylog-mongodb',
        'deployment/tj-redis',
        'deployment/tj-elasticsearch',
        'deployment/tj-nacos',
        'deployment/tj-seata-server',
        'deployment/tj-powerjob',
        'deployment/tj-canal',
        # Canal Adapter waits for the course index created by the init phase.
        # Waiting for it here would deadlock before that Job is applied.
        'deployment/tj-sentinel',
        'deployment/tj-skywalking-oap',
        'deployment/tj-skywalking-ui',
        'deployment/tj-graylog-opensearch',
        'deployment/tj-graylog'
    )) {
        Invoke-Kubectl -n tj rollout status $resource --timeout=10m
    }

    Write-Host '==> Publishing Nacos and Elasticsearch initialization data'
    & kubectl delete -k (Join-Path $PSScriptRoot 'init') --ignore-not-found=true
    if ($LASTEXITCODE -ne 0) {
        throw 'Failed to remove previous initialization jobs.'
    }
    Invoke-Kubectl apply -k (Join-Path $PSScriptRoot 'init')
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-nacos-config-init --timeout=10m
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-elasticsearch-init --timeout=10m
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-mp-db-init --timeout=10m
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-db-service-users-init --timeout=10m

    Write-Host '==> Deploying gateway, business services and frontends'
    Invoke-Kubectl apply -k (Join-Path $PSScriptRoot 'apps')
    Invoke-Kubectl -n tj wait `
        --for=condition=available deployment `
        -l app.kubernetes.io/part-of=tj `
        --timeout=10m

    $ingressClasses = & kubectl get ingressclass nginx -o name 2>$null
    if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace(($ingressClasses -join ''))) {
        Write-Warning 'IngressClass nginx is absent. Ingress was deployed but host routing is inactive.'
        Write-Warning 'Install ingress-nginx or use kubectl port-forward for local access.'
    }
}
finally {
    Pop-Location
}

Write-Host ''
Write-Host 'Deployment completed.'
Write-Host 'Public endpoints with ingress-nginx:'
Write-Host '  http://portal.localhost/'
Write-Host '  http://admin.localhost/'
Write-Host '  http://api.localhost/'
Write-Host '  http://mp-api.localhost/'
Write-Host 'Management endpoints:'
Write-Host '  http://nacos.localhost/'
Write-Host '  http://sentinel.localhost/'
Write-Host '  http://powerjob.localhost/'
Write-Host '  http://skywalking.localhost/'
Write-Host '  http://graylog.localhost/'
