<#
.SYNOPSIS
    为本地学习环境生成数据库密码、字段加密密钥和内部 PKI。

.DESCRIPTION
    结果写入 docker/.env 与 docker/tls/，两者都已被 .gitignore 排除。
    重复执行时沿用现有 .env，避免把正在使用的数据库密码改掉。
#>
[CmdletBinding()]
param(
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
$dockerDir = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $dockerDir '.env'
$tlsDir = Join-Path $dockerDir 'tls'

function New-Base64Secret {
    param([int]$ByteCount = 32)
    $buffer = New-Object byte[] $ByteCount
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($buffer) } finally { $random.Dispose() }
    return [Convert]::ToBase64String($buffer)
}

function New-DatabasePassword {
    $buffer = New-Object byte[] 24
    $random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($buffer) } finally { $random.Dispose() }
    return [Convert]::ToBase64String($buffer).Replace('+', 'A').Replace('/', 'B').TrimEnd('=')
}

if ((Test-Path $envFile) -and -not $Force) {
    if (-not (Select-String -LiteralPath $envFile -Pattern '^TJ_AIGC_DB_PASSWORD=\S+' -Quiet)) {
        Add-Content -LiteralPath $envFile -Value "TJ_AIGC_DB_PASSWORD=$(New-DatabasePassword)"
    }
    Write-Host "[=] 保留现有 $envFile"
} else {
    $services = @(
        'AUTH', 'USER', 'COURSE', 'DATA', 'EXAM', 'LEARNING', 'MEDIA',
        'MESSAGE', 'PAY', 'TRADE', 'SEARCH', 'REMARK', 'PROMOTION', 'AIGC'
    )
    $lines = New-Object System.Collections.Generic.List[string]
    $lines.Add('# 本文件由 docker/scripts/generate-local-security.ps1 生成，禁止提交。')
    $lines.Add("TJ_MYSQL_ROOT_PASSWORD=$(New-DatabasePassword)")
    foreach ($service in $services) {
        $lines.Add("TJ_${service}_DB_PASSWORD=$(New-DatabasePassword)")
    }
    $lines.Add("TJ_FIELD_ENCRYPTION_KEY=$(New-Base64Secret)")
    $lines.Add("TJ_FIELD_BLIND_INDEX_KEY=$(New-Base64Secret)")
    $lines.Add('TJ_FIELD_ENCRYPTION_ENABLED=true')
    $lines.Add('TJ_TLS_ENABLED=true')
    $lines.Add('TJ_TLS_CLIENT_AUTH=require')
    $lines.Add('TJ_HTTP_CLIENT_AUTH=want')
    $lines.Add('TJ_MTLS_ENABLED=true')
    $lines.Add('TJ_MTLS_CRL_ENABLED=true')
    $lines.Add('TJ_GATEWAY_UPSTREAM_MTLS=true')
    $lines.Add('TJ_HSTS_ENABLED=true')
    [System.IO.File]::WriteAllLines($envFile, $lines, [System.Text.UTF8Encoding]::new($false))
    Write-Host "[+] 已生成 $envFile"
}

& (Join-Path $tlsDir 'gen-internal-pki.ps1')
if ($LASTEXITCODE -ne 0) {
    throw '内部 PKI 生成失败'
}

& (Join-Path $tlsDir 'manage-internal-crl.ps1') -Generate
if ($LASTEXITCODE -ne 0) {
    throw '内部 CRL 生成失败'
}

$services = @(
    'gateway-service', 'auth-service', 'user-service', 'course-service', 'data-service',
    'exam-service', 'learning-service', 'media-service', 'message-service', 'pay-service',
    'trade-service', 'search-service', 'remark-service', 'promotion-service'
)
foreach ($service in $services) {
    $runtimeDir = Join-Path $tlsDir "runtime/$service"
    New-Item -ItemType Directory -Force -Path $runtimeDir | Out-Null
    Copy-Item -LiteralPath (Join-Path $tlsDir 'internal-ca.crt') -Destination $runtimeDir -Force
    Copy-Item -LiteralPath (Join-Path $tlsDir 'internal-ca.crl') -Destination $runtimeDir -Force
    Copy-Item -LiteralPath (Join-Path $tlsDir "$service.crt") -Destination $runtimeDir -Force
    Copy-Item -LiteralPath (Join-Path $tlsDir "$service.key") -Destination $runtimeDir -Force
}

Write-Host '[+] 本地安全材料已就绪'
