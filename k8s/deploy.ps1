param(
    [switch]$SkipBuild,
    [switch]$SkipImageImport,
    [switch]$AllowInsecure,
    [string]$NodeContainer = 'desktop-control-plane',
    [ValidateSet('managed', 'external')]
    [string]$ControlPlaneMode = 'managed',
    [string]$ExternalNacosHost,
    [string]$ExternalGatewayUrl,
    [string]$ApiHost = 'http://api.localhost',
    [string]$PortalSiteUrl = 'http://portal.localhost',
    [string]$AdminProject,
    [string]$PortalProject
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$externalControlPlane = $ControlPlaneMode -eq 'external'

if ($externalControlPlane -and [string]::IsNullOrWhiteSpace($ExternalNacosHost)) {
    throw '外部控制面模式必须提供 -ExternalNacosHost，例如 nacos.platform.internal。'
}
if ($externalControlPlane -and $ExternalNacosHost -match '://|/') {
    throw '-ExternalNacosHost 只填写 DNS 主机名，不要带 http://、端口或路径。'
}
if ($externalControlPlane -and [string]::IsNullOrWhiteSpace($ExternalGatewayUrl)) {
    throw '外部控制面模式必须提供 -ExternalGatewayUrl，例如 http://gateway.platform.internal:10010。'
}
if ($externalControlPlane -and $ExternalGatewayUrl -notmatch '^https?://') {
    throw '-ExternalGatewayUrl 必须是带 http:// 或 https:// 的地址。'
}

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
    $buildArgs = @{
        ApiHost = $ApiHost
        PortalSiteUrl = $PortalSiteUrl
    }
    if ($AdminProject) { $buildArgs.AdminProject = $AdminProject }
    if ($PortalProject) { $buildArgs.PortalProject = $PortalProject }
    & (Join-Path $PSScriptRoot 'build-images.ps1') @buildArgs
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
$externalNacosService = $null
try {
    $securitySecrets = Join-Path $PSScriptRoot 'infra/generated-security-secret.yaml'
    if (-not $AllowInsecure -and -not (Test-Path $securitySecrets)) {
        throw '缺少安全 Secret。先运行 .\k8s\generate-security-secrets.ps1；仅本地明文调试可显式加 -AllowInsecure。'
    }

    $infraKustomization = Join-Path $PSScriptRoot 'infra'
    $initKustomization = Join-Path $PSScriptRoot 'init'
    $appsKustomization = Join-Path $PSScriptRoot 'apps'
    $externalInfraFiles = @(
        'namespace.yaml', 'common-config.yaml', 'mp-api-config.yaml', 'platform-config.yaml',
        'storage.yaml', 'databases.yaml', 'middleware.yaml', 'observability.yaml'
    ) | ForEach-Object { Join-Path $PSScriptRoot "infra/$_" }
    $externalAppsFiles = @(
        'backend-services.yaml', 'aigc.yaml', 'mp-api.yaml', 'frontends.yaml'
    ) | ForEach-Object { Join-Path $PSScriptRoot "apps/$_" }
    $externalInitFiles = @(
        (Join-Path $PSScriptRoot 'init/jobs.yaml')
    )

    if ($externalControlPlane) {
        # 让现有 Nacos 复用项目内部固定地址，业务配置无需为本地/外部模式复制两份。
        $externalNacosService = Join-Path $env:TEMP ("tj-nacos-external-{0}.yaml" -f ([guid]::NewGuid()))
        @"
apiVersion: v1
kind: Service
metadata:
  name: tj-nacos
  namespace: tj
  labels:
    app.kubernetes.io/name: tj-nacos
    app.kubernetes.io/part-of: tj
spec:
  type: ExternalName
  externalName: $ExternalNacosHost
"@ | Set-Content -LiteralPath $externalNacosService -Encoding utf8
    }

    if ($externalControlPlane) {
        Write-Host '==> Deploying business middleware with external Nacos and external gateway'
    } else {
        Write-Host '==> Deploying stateful middleware'
    }
    Invoke-Kubectl apply -f (Join-Path $PSScriptRoot 'infra/namespace.yaml')
    if (Test-Path $securitySecrets) {
        Invoke-Kubectl -n tj apply -f $securitySecrets
    }
    if ($externalControlPlane) {
        foreach ($file in $externalInfraFiles) {
            Invoke-Kubectl apply -f $file
        }
    } else {
        Invoke-Kubectl apply -k $infraKustomization
    }
    if ($externalControlPlane) {
        Invoke-Kubectl apply -f $externalNacosService
        $gatewayPatch = '{"data":{"GATEWAY_BASE_URL":"' + $ExternalGatewayUrl + '"}}'
        Invoke-Kubectl -n tj patch configmap mp-api-config --type merge -p $gatewayPatch
    }

    $rolloutResources = @(
        'statefulset/tj-mysql',
        'statefulset/powerjob-mysql',
        'statefulset/tj-rabbitmq',
        'statefulset/tj-graylog-mongodb',
        'deployment/tj-redis',
        'deployment/tj-mp-redis',
        'deployment/tj-elasticsearch',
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
    )
    if (-not $externalControlPlane) {
        $rolloutResources += 'deployment/tj-nacos'
    }
    foreach ($resource in $rolloutResources) {
        Invoke-Kubectl -n tj rollout status $resource --timeout=10m
    }

    if ($externalControlPlane) {
        Write-Host '==> Initializing Elasticsearch and database accounts'
    } else {
        Write-Host '==> Publishing Nacos and Elasticsearch initialization data'
    }
    if ($externalControlPlane) {
        foreach ($file in $externalInitFiles) {
            & kubectl delete -f $file --ignore-not-found=true
            if ($LASTEXITCODE -ne 0) {
                throw "Failed to remove previous initialization jobs from $file."
            }
        }
        foreach ($file in $externalInitFiles) {
            Invoke-Kubectl apply -f $file
        }
    } else {
        & kubectl delete -k $initKustomization --ignore-not-found=true
        if ($LASTEXITCODE -ne 0) {
            throw 'Failed to remove previous initialization jobs.'
        }
        Invoke-Kubectl apply -k $initKustomization
    }
    if (-not $externalControlPlane) {
        Invoke-Kubectl -n tj wait --for=condition=complete job/tj-nacos-config-init --timeout=10m
    }
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-elasticsearch-init --timeout=10m
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-mp-db-init --timeout=10m
    Invoke-Kubectl -n tj wait --for=condition=complete job/tj-db-service-users-init --timeout=10m

    if ($externalControlPlane) {
        Write-Host '==> Deploying business services and frontends'
    } else {
        Write-Host '==> Deploying gateway, business services and frontends'
    }
    if ($externalControlPlane) {
        foreach ($file in $externalAppsFiles) {
            Invoke-Kubectl apply -f $file
        }
    } else {
        Invoke-Kubectl apply -k $appsKustomization
    }
    if ($externalControlPlane) {
        $externalDeployments = @(
            'auth-service', 'user-service', 'course-service', 'data-service', 'exam-service',
            'learning-service', 'media-service', 'message-service', 'pay-service', 'trade-service',
            'search-service', 'remark-service', 'promotion-service', 'aigc-service',
            'tj-mp-api', 'tj-portal', 'tj-admin'
        )
        foreach ($deployment in $externalDeployments) {
            Invoke-Kubectl -n tj wait --for=condition=available "deployment/$deployment" --timeout=10m
        }
    } else {
        Invoke-Kubectl -n tj wait `
            --for=condition=available deployment `
            -l app.kubernetes.io/part-of=tj `
            --timeout=10m
    }

    if (-not $externalControlPlane) {
        $ingressClasses = & kubectl get ingressclass nginx -o name 2>$null
        if ($LASTEXITCODE -ne 0 -or [string]::IsNullOrWhiteSpace(($ingressClasses -join ''))) {
            Write-Warning 'IngressClass nginx is absent. Ingress was deployed but host routing is inactive.'
            Write-Warning 'Install ingress-nginx or use kubectl port-forward for local access.'
        }
    }
}
finally {
    if ($externalNacosService -and (Test-Path $externalNacosService)) {
        Remove-Item -LiteralPath $externalNacosService -Force
    }
    Pop-Location
}

Write-Host ''
Write-Host 'Deployment completed.'
if ($externalControlPlane) {
    Write-Host 'External control plane mode is active.'
    Write-Host 'Nacos and gateway were not created by this deployment.'
    Write-Host 'Point Portal, Admin and MP API build-time URLs to the existing gateway.'
} else {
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
}
