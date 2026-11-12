<#
.SYNOPSIS
    生成、签发和检查内部 CA 的 CRL。

.PARAMETER Revoke
    要吊销的服务名，例如 remark-service。

.PARAMETER Generate
    根据当前证书和吊销标记重新生成 CRL。

.PARAMETER Check
    检查 CRL 是否仍有效，临期或过期时返回非零退出码。
#>
[CmdletBinding()]
param(
    [string]$OutDir,
    [string]$Revoke,
    [switch]$Generate,
    [switch]$Check,
    [int]$CrlDays = 30,
    [int]$WarnDays = 7
)

$ErrorActionPreference = 'Stop'
if ([string]::IsNullOrWhiteSpace($OutDir)) {
    $OutDir = if ($PSScriptRoot) { $PSScriptRoot } else { Join-Path (Get-Location).Path 'docker/tls' }
}

function Resolve-OpenSsl {
    $cmd = Get-Command openssl -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    foreach ($candidate in @(
        'E:\Git\usr\bin\openssl.exe',
        'C:\Program Files\Git\usr\bin\openssl.exe',
        'C:\Program Files\Git\mingw64\bin\openssl.exe',
        '/usr/bin/openssl'
    )) {
        if (Test-Path $candidate) { return $candidate }
    }
    throw 'openssl not found'
}

$openssl = Resolve-OpenSsl
$errFile = Join-Path ([System.IO.Path]::GetTempPath()) 'internal-crl-openssl-err.txt'
$caCrt = Join-Path $OutDir 'internal-ca.crt'
$caKey = Join-Path $OutDir 'internal-ca.key'
$crlFile = Join-Path $OutDir 'internal-ca.crl'
$caDir = Join-Path $OutDir '_ca'
$indexFile = Join-Path $caDir 'index.txt'
$serialFile = Join-Path $caDir 'serial'
$crlNumberFile = Join-Path $caDir 'crlnumber'
$configFile = Join-Path $caDir 'openssl.cnf'
$newCertsDir = Join-Path $caDir 'newcerts'
$revokedDir = Join-Path $caDir 'revoked'

function ConvertFrom-OpenSslDate {
    param([string]$Raw)
    $body = (($Raw -replace '^[^=]+=', '') -replace '\s+', ' ').Trim() -replace '\s*GMT\s*$', ''
    return [datetime]::ParseExact(
        $body,
        'MMM d HH:mm:ss yyyy',
        [System.Globalization.CultureInfo]::InvariantCulture,
        [System.Globalization.DateTimeStyles]::AssumeUniversal)
}

function Ensure-CaState {
    New-Item -ItemType Directory -Force -Path $caDir, $newCertsDir, $revokedDir | Out-Null
    if (-not (Test-Path $serialFile)) { Set-Content -Path $serialFile -Value '1000' -Encoding ascii }
    if (-not (Test-Path $crlNumberFile)) { Set-Content -Path $crlNumberFile -Value '1000' -Encoding ascii }
    if (-not (Test-Path $indexFile)) { Set-Content -Path $indexFile -Value '' -Encoding ascii }
    $config = @"
[ca]
default_ca = CA_default

[CA_default]
dir = $($caDir.Replace('\', '/'))
database = `$dir/index.txt
new_certs_dir = `$dir/newcerts
certificate = $($caCrt.Replace('\', '/'))
private_key = $($caKey.Replace('\', '/'))
serial = `$dir/serial
crlnumber = `$dir/crlnumber
default_md = sha256
default_days = 90
default_crl_days = $CrlDays
policy = policy_anything
unique_subject = no

[policy_anything]
commonName = supplied

[crl_ext]
authorityKeyIdentifier = keyid:always
"@
    [System.IO.File]::WriteAllText($configFile, $config, [System.Text.ASCIIEncoding]::new())
}

function Write-CaIndex {
    $lines = New-Object System.Collections.Generic.List[string]
    foreach ($cert in Get-ChildItem -Path $OutDir -Filter '*-service.crt' -File) {
        $service = $cert.BaseName
        $serialRaw = (& $openssl x509 -in $cert.FullName -noout -serial).Trim()
        $endRaw = (& $openssl x509 -in $cert.FullName -noout -enddate).Trim()
        $subjectRaw = (& $openssl x509 -in $cert.FullName -noout -subject -nameopt RFC2253).Trim()
        if ($LASTEXITCODE -ne 0) { continue }
        $serial = ($serialRaw -replace '^serial=', '').ToUpperInvariant()
        $expiry = (ConvertFrom-OpenSslDate $endRaw).ToUniversalTime().ToString('yyMMddHHmmss')
        $subject = $subjectRaw -replace '^subject=', ''
        $marker = Join-Path $revokedDir "$service.txt"
        if (Test-Path $marker) {
            $revokedAt = (Get-Content -Path $marker -Raw).Trim()
            $lines.Add("R`t${expiry}Z`t$revokedAt,keyCompromise`t$serial`tunknown`t$subject")
        } else {
            $lines.Add("V`t${expiry}Z`t`t$serial`tunknown`t$subject")
        }
    }
    [System.IO.File]::WriteAllLines($indexFile, $lines, [System.Text.ASCIIEncoding]::new())
}

function Generate-Crl {
    Ensure-CaState
    if (-not (Test-Path $caCrt) -or -not (Test-Path $caKey)) {
        throw '内部 CA 证书或私钥不存在，请先运行 gen-internal-pki.ps1'
    }
    Write-CaIndex
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $openssl ca -config $configFile -gencrl -crldays $CrlDays -out $crlFile 2> $errFile | Out-Null
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previous
    }
    if ($code -ne 0 -or -not (Test-Path $crlFile)) {
        $detail = if (Test-Path $errFile) { Get-Content $errFile -Raw } else { '' }
        throw "CRL 生成失败：$detail"
    }
    Write-Host "[+] CRL 已生成：$crlFile"
}

if ($Revoke) {
    $cert = Join-Path $OutDir "$Revoke.crt"
    if (-not (Test-Path $cert)) { throw "证书不存在：$cert" }
    New-Item -ItemType Directory -Force -Path $revokedDir | Out-Null
    $timestamp = (Get-Date).ToUniversalTime().ToString('yyMMddHHmmss')
    Set-Content -Path (Join-Path $revokedDir "$Revoke.txt") -Value "${timestamp}Z" -Encoding ascii
    Generate-Crl
}

if ($Generate -or (!$Check -and !$Revoke)) {
    Generate-Crl
}

if ($Check) {
    if (-not (Test-Path $crlFile)) {
        Write-Host '[x] CRL 不存在'
        exit 1
    }
    $nextRaw = (& $openssl crl -in $crlFile -noout -nextupdate).Trim()
    if ($LASTEXITCODE -ne 0 -or -not $nextRaw) {
        Write-Host '[x] CRL 无法读取'
        exit 1
    }
    $next = ConvertFrom-OpenSslDate $nextRaw
    $days = [int]($next.ToUniversalTime() - (Get-Date).ToUniversalTime()).TotalDays
    if ($days -le $WarnDays) {
        Write-Host "[x] CRL 将在 $days 天后过期"
        exit 1
    }
    Write-Host "[+] CRL 还有 $days 天有效"
}
