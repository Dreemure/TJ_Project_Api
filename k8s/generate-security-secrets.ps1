#Requires -Version 7.2
$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile = Join-Path $repoRoot 'docker/.env'
$keyDir = Join-Path $repoRoot 'docker/keys'
$outputPath = Join-Path $PSScriptRoot 'infra/generated-security-secret.yaml'

if (-not (Test-Path $envFile)) {
    & (Join-Path $repoRoot 'docker/scripts/generate-local-security.ps1')
}

# docker/keys 已被整个 gitignore，新克隆的仓库里不存在；JWT 密钥对就写在这里。
New-Item -ItemType Directory -Force -Path $keyDir | Out-Null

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

$esPassword = $envValues['TJ_ELASTICSEARCH_PASSWORD']
if ([string]::IsNullOrWhiteSpace($esPassword)) {
    $esPassword = [Convert]::ToHexString([System.Security.Cryptography.RandomNumberGenerator]::GetBytes(24)).ToLowerInvariant()
    Add-Content -LiteralPath $envFile -Value "TJ_ELASTICSEARCH_PASSWORD=$esPassword"
}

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
  TJ_ELASTICSEARCH_USERNAME: "elastic"
  TJ_ELASTICSEARCH_PASSWORD: "$esPassword"
"@

function New-SigningSecret([string]$name, [string]$keyPrefix) {
    $privatePath = Join-Path $keyDir "$keyPrefix-private.pem"
    $publicPath = Join-Path $keyDir "$keyPrefix-public.pem"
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
$mpJwtPath = Join-Path $keyDir 'mp-jwt-secret'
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

$content = @($dbSecret, $securitySecret, $signingSecret, $mpSigningSecret, $mpSecret) -join "`n---`n"
[System.IO.File]::WriteAllText($outputPath, $content, [System.Text.UTF8Encoding]::new($false))
Write-Host "Generated $outputPath"
