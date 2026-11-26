#Requires -Version 7.2

<#
.SYNOPSIS
    为本地学习环境生成数据库密码、字段加密密钥和 JWT 签名密钥对。

.DESCRIPTION
    结果写入 docker/.env 与 docker/keys/，两者都已被 .gitignore 排除。
    重复执行时沿用现有 .env 与现有密钥对，避免把正在使用的东西改掉。
    内部 PKI（服务证书 / CA / CRL）已于 2026-11 随链路 mTLS 一起删除，
    这里只产出 JWT 相关的密钥材料。
#>
[CmdletBinding()]
param(
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
$dockerDir = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $dockerDir '.env'
$keyDir = Join-Path $dockerDir 'keys'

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
    foreach ($service in $services) {
        $lines.Add("TJ_${service}_DB_PASSWORD=$(New-DatabasePassword)")
    }
    $lines.Add("TJ_FIELD_ENCRYPTION_KEY=$(New-Base64Secret)")
    $lines.Add("TJ_FIELD_BLIND_INDEX_KEY=$(New-Base64Secret)")
    $lines.Add('TJ_FIELD_ENCRYPTION_ENABLED=true')
    $lines.Add('TJ_HSTS_ENABLED=true')
    [System.IO.File]::WriteAllLines($envFile, $lines, [System.Text.UTF8Encoding]::new($false))
    Write-Host "[+] 已生成 $envFile"
}

# ==================== JWT 签名密钥对 ====================
# 两类用途，四个文件，文件名与 k8s/generate-security-secrets.ps1 完全一致，
# 所以本地生成过的密钥可以直接被集群复用（反过来也行）。
#   gateway-jwt-*    ：网关签发/验签用的 RSA 密钥对
#   mp-gateway-jwt-* ：mp-api（BFF）签发短期学员委托凭证，网关用它验签
# 只在缺失时生成：已存在就跳过，避免每次跑脚本都把正在用的密钥换掉。

function New-RsaKeyPair {
    param(
        [Parameter(Mandatory)][string]$PrivatePath,
        [Parameter(Mandatory)][string]$PublicPath
    )
    if ((Test-Path -LiteralPath $PrivatePath) -and (Test-Path -LiteralPath $PublicPath)) {
        Write-Host "[=] 保留现有 $(Split-Path -Leaf $PrivatePath)"
        return
    }
    # PKCS#8 私钥 + X.509 SPKI 公钥：RS256 验签方（java-jwt / Node）都读这两种格式
    $rsa = [System.Security.Cryptography.RSA]::Create()
    try {
        $rsa.KeySize = 2048
        [System.IO.File]::WriteAllText($PrivatePath, $rsa.ExportPkcs8PrivateKeyPem())
        [System.IO.File]::WriteAllText($PublicPath, $rsa.ExportSubjectPublicKeyInfoPem())
    }
    finally {
        $rsa.Dispose()
    }
    Write-Host "[+] 已生成 $(Split-Path -Leaf $PrivatePath) / $(Split-Path -Leaf $PublicPath)"
}

New-Item -ItemType Directory -Force -Path $keyDir | Out-Null

New-RsaKeyPair -PrivatePath (Join-Path $keyDir 'gateway-jwt-private.pem') `
    -PublicPath (Join-Path $keyDir 'gateway-jwt-public.pem')
New-RsaKeyPair -PrivatePath (Join-Path $keyDir 'mp-gateway-jwt-private.pem') `
    -PublicPath (Join-Path $keyDir 'mp-gateway-jwt-public.pem')

$mpJwtPath = Join-Path $keyDir 'mp-jwt-secret'
if (-not (Test-Path -LiteralPath $mpJwtPath)) {
    [System.IO.File]::WriteAllText($mpJwtPath, (New-Base64Secret))
    Write-Host '[+] 已生成 mp-jwt-secret'
}
else {
    Write-Host '[=] 保留现有 mp-jwt-secret'
}

Write-Host ''
Write-Host '本地串起小程序链路还需要两个外部配置（路径按你的启动目录调整）：'
Write-Host "  mp-api  ：GATEWAY_JWT_PRIVATE_KEY_PATH=<仓库>/docker/keys/mp-gateway-jwt-private.pem"
Write-Host "            JWT_SECRET=<mp-jwt-secret 文件内容>"
Write-Host "  gateway ：启动参数 --tj.auth.jwt.mp-public-key-path=file:<仓库>/docker/keys/mp-gateway-jwt-public.pem"
Write-Host '  两边缺一个，小程序登录都会停在 401（网关验不了 mp-api 签的委托凭证）。'

Write-Host '[+] 本地安全材料已就绪'
