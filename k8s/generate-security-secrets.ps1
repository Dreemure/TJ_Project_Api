#Requires -Version 7.2
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot 'docker/.env'
$tlsDir = Join-Path $repoRoot 'docker/tls'
$outputPath = Join-Path $PSScriptRoot 'infra/generated-security-secret.yaml'

if (-not (Test-Path $envFile) -or -not (Test-Path (Join-Path $tlsDir 'internal-ca.crl'))) {
    & (Join-Path $repoRoot 'docker/scripts/generate-local-security.ps1')
}

$envValues = @{}
Get-Content $envFile | ForEach-Object {
    if ($_ -match '^([^#=]+)=(.*)$') {
        $envValues[$matches[1]] = $matches[2]
    }
}

function Require-EnvValue {
    param([string]$Name)
    if (-not $envValues.ContainsKey($Name) -or [string]::IsNullOrWhiteSpace($envValues[$Name])) {
        throw "docker/.env 缺少 $Name"
    }
    return $envValues[$Name]
}

function To-Base64 {
    param([byte[]]$Bytes)
    return [Convert]::ToBase64String($Bytes)
}

$services = @(
    'auth', 'user', 'course', 'data', 'exam', 'learning', 'media',
    'message', 'pay', 'trade', 'search', 'remark', 'promotion', 'aigc'
)

$dbLines = New-Object System.Collections.Generic.List[string]
foreach ($service in $services) {
    $upper = $service.ToUpperInvariant()
    $value = Require-EnvValue "TJ_${upper}_DB_PASSWORD"
    $dbLines.Add("  TJ_${upper}_DB_PASSWORD: $([Convert]::ToBase64String([System.Text.Encoding]::UTF8.GetBytes($value)))")
}
$dbSecret = @"
apiVersion: v1
kind: Secret
metadata:
  name: tj-db-service-secrets
type: Opaque
data:
$($dbLines -join "`n")
"@

$securitySecret = @"
apiVersion: v1
kind: Secret
metadata:
  name: tj-security-secret
type: Opaque
stringData:
  TJ_FIELD_ENCRYPTION_ENABLED: "true"
  TJ_FIELD_ENCRYPTION_KEY: "$(Require-EnvValue 'TJ_FIELD_ENCRYPTION_KEY')"
  TJ_FIELD_BLIND_INDEX_KEY: "$(Require-EnvValue 'TJ_FIELD_BLIND_INDEX_KEY')"
  TJ_TLS_ENABLED: "true"
  TJ_TLS_CLIENT_AUTH: "require"
  TJ_HTTP_CLIENT_AUTH: "want"
  TJ_MTLS_ENABLED: "true"
  TJ_MTLS_CRL_ENABLED: "true"
  TJ_TLS_CA: "file:/app/keys/internal-ca.crt"
  TJ_TLS_CRL: "file:/app/keys/internal-ca.crl"
"@

$serviceNames = @(
    'gateway-service', 'auth-service', 'user-service', 'course-service', 'data-service',
    'exam-service', 'learning-service', 'media-service', 'message-service', 'pay-service',
    'trade-service', 'search-service', 'remark-service', 'promotion-service', 'aigc-service'
)
$tlsDocuments = New-Object System.Collections.Generic.List[string]
foreach ($service in $serviceNames) {
    $entries = New-Object System.Collections.Generic.List[string]
    foreach ($name in @('internal-ca.crt', 'internal-ca.crl')) {
        $path = Join-Path $tlsDir $name
        $entries.Add("  ${name}: $(To-Base64 ([System.IO.File]::ReadAllBytes($path)))")
    }
    foreach ($extension in @('crt', 'key')) {
        $name = "$service.$extension"
        $path = Join-Path $tlsDir $name
        if (-not (Test-Path $path)) { throw "TLS 文件不存在：$path" }
        $entries.Add("  ${name}: $(To-Base64 ([System.IO.File]::ReadAllBytes($path)))")
    }
    $tlsDocuments.Add(@"
apiVersion: v1
kind: Secret
metadata:
  name: tj-tls-$service
type: Opaque
data:
$($entries -join "`n")
"@)
}

function New-SigningSecret([string]$name, [string]$keyPrefix) {
    $privatePath = Join-Path $tlsDir "$keyPrefix-private.pem"
    $publicPath = Join-Path $tlsDir "$keyPrefix-public.pem"
    $rsa = [System.Security.Cryptography.RSA]::Create()
    try {
        if (Test-Path -LiteralPath $privatePath) {
            $rsa.ImportFromPem([System.IO.File]::ReadAllText($privatePath))
        } else {
            $rsa.KeySize = 2048
            [System.IO.File]::WriteAllText($privatePath, $rsa.ExportPkcs8PrivateKeyPem())
        }
        [System.IO.File]::WriteAllText($publicPath, $rsa.ExportSubjectPublicKeyInfoPem())
    }
    finally {
        $rsa.Dispose()
    }

    return @"
apiVersion: v1
kind: Secret
metadata:
  name: $name
type: Opaque
data:
  private_key.pem: $(To-Base64 ([System.IO.File]::ReadAllBytes($privatePath)))
  public_key.pem: $(To-Base64 ([System.IO.File]::ReadAllBytes($publicPath)))
"@
}

$signingSecret = New-SigningSecret 'gateway-signing-key' 'gateway-jwt'
$mpSigningSecret = New-SigningSecret 'mp-gateway-signing-key' 'mp-gateway-jwt'
$mpJwtPath = Join-Path $tlsDir 'mp-jwt-secret'
if (-not (Test-Path -LiteralPath $mpJwtPath)) {
    $mpJwt = [Convert]::ToBase64String([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(48))
    [System.IO.File]::WriteAllText($mpJwtPath, $mpJwt)
}
$mpSecret = @"
apiVersion: v1
kind: Secret
metadata:
  name: mp-api-secret
type: Opaque
data:
  JWT_SECRET: $(To-Base64 ([System.IO.File]::ReadAllBytes($mpJwtPath)))
"@

$content = (@($dbSecret, $securitySecret, $signingSecret, $mpSigningSecret, $mpSecret) + $tlsDocuments) -join "`n---`n"
[System.IO.File]::WriteAllText($outputPath, $content, [System.Text.UTF8Encoding]::new($false))
Write-Host "Generated $outputPath"
