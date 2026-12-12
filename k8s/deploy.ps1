#Requires -Version 7.2
[CmdletBinding()]
param(
    [string]$Context,
    [ValidateSet('Auto', 'Preloaded', 'Registry')]
    [string]$ImageSource = 'Auto',
    [ValidatePattern('^[a-z0-9][a-z0-9.:-]*(/[a-z0-9][a-z0-9._-]*)*$')]
    [string]$ImageRepository = 'tj',
    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$')]
    [string]$ImageTag = 'dev',
    [ValidatePattern('^[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}$')]
    [string]$SeataImageTag = '2.5.0-mysql',
    [string]$NodeContainer = 'desktop-control-plane',
    [ValidatePattern('^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$')]
    [string]$IngressClass,
    [switch]$DemoAccounts,
    [switch]$Observability,
    [switch]$InfrastructureOnly,
    [string]$Timeout = '15m'
)

$ErrorActionPreference = 'Stop'

function Invoke-Kubectl {
    & kubectl --context $Context @args
    if ($LASTEXITCODE -ne 0) {
        throw "kubectl $($args -join ' ') failed (exit $LASTEXITCODE)."
    }
}

function Read-Manifests {
    param([string]$Layer)
    $manifest = (Invoke-Kubectl kustomize (Join-Path $PSScriptRoot $Layer)) -join "`n"
    $manifest = $manifest -creplace '(?m)^([ \t]*(?:- )?image: )tj/(tj-[a-z-]+):dev$', ('$1' + "$ImageRepository/" + '$2' + ":${ImageTag}")
    return $manifest -creplace '(?m)^([ \t]*(?:- )?image: )tj/seata-server:2\.5\.0-mysql$', ('$1' + "$ImageRepository/seata-server:${SeataImageTag}")
}

function Apply-Manifests {
    param([string]$Manifest, [switch]$OutputNames)
    $arguments = @('apply', '-f', '-')
    if ($OutputNames) { $arguments += @('-o', 'name') }
    $Manifest | & kubectl --context $Context -n tj @arguments
    if ($LASTEXITCODE -ne 0) { throw 'Failed to apply Kubernetes manifests.' }
}

function Wait-Rollouts {
    param([string[]]$Resources)
    $workloads = @($Resources | Where-Object { $_ -match '^(deployment|statefulset)(\.apps)?/' })
    if ($workloads.Count) {
        Invoke-Kubectl -n tj rollout status @workloads "--timeout=$Timeout"
    }
}

if (-not $Context) {
    $Context = & kubectl config current-context
    if ($LASTEXITCODE -ne 0 -or -not $Context) { throw 'Select a Kubernetes context first.' }
}
Write-Host "==> Kubernetes context: $Context"
Invoke-Kubectl wait nodes --all --for=condition=Ready --timeout=60s

if ($IngressClass) {
    if ($InfrastructureOnly) { throw '-IngressClass requires the application phase.' }
    if ($DemoAccounts) { throw '-DemoAccounts is intended for local port-forward access and cannot be combined with -IngressClass.' }
    Invoke-Kubectl get ingressclass $IngressClass -o name

    # 入口 TLS 预检：证书 Secret 不存在时直接失败，避免部署一个“看起来启用了 HTTPS”但实际回落到默认证书的入口
    $ingressRaw = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'apps/ingress.yaml') -Raw
    $secretName = [regex]::Match($ingressRaw, '(?m)^\s*secretName:\s*(\S+)\s*$').Groups[1].Value
    if (-not $secretName) { throw 'apps/ingress.yaml 未配置 spec.tls[].secretName，无法启用 HTTPS。' }
    & kubectl -n tj get secret $secretName -o name 2>$null | Out-Null
    if ($LASTEXITCODE -ne 0) {
        throw "未找到 TLS Secret '$secretName'。先生成证书（docs/ingress-tls.md §3），或换成真实域名证书后再部署。"
    }
    if ($ingressRaw -match '\.localhost') {
        Write-Warning 'ingress 仍使用 *.localhost 域名：在服务器上需要换成真实域名，并让证书 SAN 对齐。'
    }
}

$securitySecrets = Join-Path $PSScriptRoot 'infra/generated-security-secret.yaml'
if (-not (Test-Path -LiteralPath $securitySecrets)) {
    throw 'Missing generated Secrets. Run k8s/generate-security-secrets.ps1 first.'
}
$infra = Read-Manifests 'infra'
$init = Read-Manifests 'init'
$apps = if (-not $InfrastructureOnly) {
    $appLayer = if ($DemoAccounts) { 'local-apps' } else { 'apps' }
    Read-Manifests $appLayer
}
$observabilityManifest = if ($Observability) { Read-Manifests 'observability' }

if ($ImageSource -eq 'Auto') {
    $localImages = @(
        [regex]::Matches("$infra`n$apps", '(?m)^[ \t]*(?:- )?image: (\S+)$') |
            ForEach-Object { $_.Groups[1].Value } |
            Where-Object { $_ -like "$ImageRepository/*" } |
            Sort-Object -Unique
    )
    & (Join-Path $PSScriptRoot 'import-images.ps1') -Context $Context -NodeContainer $NodeContainer -Images $localImages
}

try {
    Write-Host '==> Applying infrastructure and Secrets'
    Invoke-Kubectl apply -f (Join-Path $PSScriptRoot 'infra/namespace.yaml')
    Invoke-Kubectl -n tj apply -f $securitySecrets
    $infraResources = @(Apply-Manifests $infra -OutputNames)

    Write-Host '==> Running initialization Jobs'
    # Job pod templates are immutable. On redeploy, execute the idempotent tasks again.
    Invoke-Kubectl -n tj delete -k (Join-Path $PSScriptRoot 'init') --ignore-not-found=true "--timeout=$Timeout"
    $jobs = @(Apply-Manifests $init -OutputNames)
    Invoke-Kubectl -n tj wait --for=condition=complete @jobs "--timeout=$Timeout"
    Wait-Rollouts $infraResources

    if ($Observability) {
        Write-Host '==> Applying optional observability workloads'
        Wait-Rollouts @(Apply-Manifests $observabilityManifest -OutputNames)
    }

    if (-not $InfrastructureOnly) {
        Write-Host '==> Applying application workloads'
        Wait-Rollouts @(Apply-Manifests $apps -OutputNames)
        if ($IngressClass) {
            $ingress = Get-Content -LiteralPath (Join-Path $PSScriptRoot 'apps/ingress.yaml') -Raw
            Apply-Manifests ($ingress -replace '(?m)^([ \t]*ingressClassName: ).*$', ('$1' + $IngressClass))
        }
    }

    Invoke-Kubectl -n tj get 'pods,svc,pvc,jobs'
}
catch {
    & kubectl --context $Context -n tj get pods,jobs,pvc -o wide
    & kubectl --context $Context -n tj get events --sort-by=.lastTimestamp
    throw
}
