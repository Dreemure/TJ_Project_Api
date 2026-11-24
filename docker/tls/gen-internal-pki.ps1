<#
.SYNOPSIS
    Generate the internal mTLS PKI for TJ_Project_Api: one private CA + one certificate per service.

.DESCRIPTION
    Produces the transport-layer material for the two hops that HTTPS does NOT cover:
      * gateway -> business service HTTP (Spring Cloud Gateway `lb://` routes)
      * service <-> service gRPC (port = HTTP port + 1000)

    Why a private CA instead of self-signed certs:
      Self-signed certificates cannot verify each other, so every service would have to
      trust every other service's certificate individually. "Who is this peer" then degrades
      into "is it in my list", and adding a service means editing every existing service's
      config. With a CA a peer only trusts ONE certificate, and new services need no changes
      anywhere else.

    Why one certificate per service instead of a shared one:
      The CN/SAN *is* the service identity. A shared certificate means every service shares
      one identity, so any single compromised container can impersonate all of them -- which
      is exactly the threat being closed (forging the `user-info` header). Split into 14,
      a compromised `remark-service` cannot impersonate `auth-service`.

.PARAMETER OutDir
    Output directory. Defaults to this script's directory (docker/tls, gitignored).

.PARAMETER Days
    Leaf certificate validity in days. Default 90.

    Why 90 and not 825:
      825 was the old public-CA maximum, and this project inherited it. An internal CA is not
      bound by the CA/B Forum rules, so 825 is not a compliance violation -- but it is a
      security problem here, because **this PKI has no revocation mechanism** (no CRL, no OCSP).
      With no way to revoke, the certificate lifetime IS the exposure window: if a service key
      leaks, it stays usable until expiry. 825 days of usable stolen credentials is not
      acceptable; 90 days is the common industry choice (and what public CAs now issue).

    Shortening the lifetime is the cheapest meaningful hardening available, because it needs
    no extra infrastructure -- unlike adding CRL, which needs a distribution mechanism.
    Renew with -Force (or a scheduled job) before expiry; use -CheckExpiry to monitor.

.PARAMETER CheckExpiry
    Do not generate anything. Only report the remaining validity of every certificate in
    OutDir and exit non-zero when any of them is expiring soon (see -WarnDays).

    Intended for a daily scheduled task: non-zero exit means "renew now".

.PARAMETER WarnDays
    Threshold used by -CheckExpiry. Default 30.

.PARAMETER Force
    Re-issue certificates that already exist. Without it the script is idempotent.

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1
    powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1 -Force
    powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1 -CheckExpiry

.NOTES
    WARNING: the output (especially internal-ca.key and every *.key) must NEVER be committed.
    docker/tls/ is excluded in .gitignore. In production keep private keys in a secret manager
    (Vault / KMS / cloud Secrets Manager) and deliver them at deploy time only.

    Known gap (see docs/security-audit.md): there is no CRL/OCSP. A leaked leaf key cannot be
    revoked -- only the short lifetime limits the damage. Closing that gap needs either a CRL
    distribution point or a real PKI (Vault / cert-manager).
#>
[CmdletBinding()]
param(
    # Empty = use this script's directory. Cannot be written as `= $PSScriptRoot`:
    # Windows PowerShell 5.1 evaluates param defaults BEFORE $PSScriptRoot is set, which
    # throws "Cannot bind argument to parameter 'Path' because it is an empty string".
    [string]$OutDir,
    [int]$Days = 90,
    [switch]$CheckExpiry,
    [int]$WarnDays = 30,
    [switch]$Force
)

$ErrorActionPreference = 'Stop'

if ([string]::IsNullOrWhiteSpace($OutDir)) {
    $OutDir = if ($PSScriptRoot) { $PSScriptRoot } else { Join-Path (Get-Location).Path 'docker/tls' }
}

# ---------------------------------------------------------------------------
# 0. Locate openssl
# ---------------------------------------------------------------------------
function Resolve-OpenSsl {
    $cmd = Get-Command openssl -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @(
        'E:\Git\usr\bin\openssl.exe',
        'C:\Program Files\Git\usr\bin\openssl.exe',
        'C:\Program Files\Git\mingw64\bin\openssl.exe',
        '/usr/bin/openssl',
        '/usr/local/bin/openssl'
    )
    foreach ($c in $candidates) { if (Test-Path $c) { return $c } }
    throw 'openssl not found. Install OpenSSL, or put Git for Windows usr\bin on PATH.'
}

$script:openssl = Resolve-OpenSsl
$script:errFile = Join-Path ([System.IO.Path]::GetTempPath()) 'pki-openssl-err.txt'

<#
  Wrapper around native openssl calls.

  Why it exists: openssl writes its progress output (the "....+++...." key-generation dots)
  to stderr. Windows PowerShell 5.1 turns ANY native stderr output into an ErrorRecord, so
  with $ErrorActionPreference='Stop' the script dies mid-way with a bogus terminating error
  even though openssl succeeded -- leaving a half-generated PKI behind.

  So: capture stderr to a file, let the exit code decide success, and only surface stderr
  when the call actually failed.
#>
function Invoke-OpenSsl {
    param(
        [Parameter(Mandatory = $true)][string[]]$Arguments,
        [string]$What = 'openssl'
    )
    $prev = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $script:openssl @Arguments 2> $script:errFile | Out-Null
        $code = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $prev
    }
    if ($code -ne 0) {
        $err = ''
        if (Test-Path $script:errFile) { $err = (Get-Content $script:errFile -Raw) }
        throw "$What failed (exit $code).`n$err"
    }
}

Write-Host "[i] openssl: $script:openssl"
Write-Host "[i] $(& $script:openssl version 2>$null)"
Write-Host ''

# ---------------------------------------------------------------------------
# 1. Service inventory
# ---------------------------------------------------------------------------
<#
  The certificate CN must equal the *service name*, which is also used for:
    * Nacos service discovery  -> spring.application.name
    * gRPC channel name        -> spring.grpc.client.channel.<name>.target

  Why so many SAN entries:
    * <svc>                 -> service identity used for certificate verification
    * <svc>.tj-spring       -> legacy alias kept for existing certificate consumers
    * localhost / 127.0.0.1 -> local debugging
#>
$services = @(
    'gateway-service',
    'auth-service',
    'user-service',
    'course-service',
    'data-service',
    'exam-service',
    'learning-service',
    'media-service',
    'message-service',
    'pay-service',
    'trade-service',
    'search-service',
    'remark-service',
    'promotion-service',
    'aigc-service'
)

<#
  数据面（中间件）的证书也在同一套 CA 下签发：

    redis         -> Redis 的 TLS 服务端证书
    rabbitmq      -> RabbitMQ 的 TLS 监听（AMQP 与 TLS 管理台）
    elasticsearch -> Elasticsearch 的 HTTP / transport TLS

  为什么必须放进这个脚本：否则它们的证书只能手工 openssl 生成，
  既不可重复、也不参与统一的到期检查，CA 轮换时更是没人记得换它们。
  放进来的代价只是多三个文件，收益是"一次生成、一起检查、一起轮换"。
#>
$dataPlaneServices = @('redis', 'rabbitmq', 'elasticsearch')
$services += $dataPlaneServices

# ---------------------------------------------------------------------------
# 2. Prepare output directory
# ---------------------------------------------------------------------------
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$caKey = Join-Path $OutDir 'internal-ca.key'
$caCrt = Join-Path $OutDir 'internal-ca.crt'

Write-Host "=== OutDir : $OutDir"
Write-Host "=== Service: $($services.Count)"
Write-Host ''

# ---------------------------------------------------------------------------
# 2b. Expiry check mode (-CheckExpiry)
# ---------------------------------------------------------------------------
<#
  Why this mode exists:
    Without it, the only way to notice an expired certificate is for a service to start
    failing -- and because all 14 certificates are issued in one batch, they expire at
    nearly the same moment, so the failure looks like "every service broke at once" rather
    than "a certificate expired". Certificate expiry is one of the most common
    self-inflicted outages precisely because nothing warns you in advance.

  Contract (matters for automation):
    * exit 0  -> everything has more than $WarnDays left
    * exit 1  -> at least one certificate is expiring soon (or already expired / unreadable)
    * prints one line per certificate so the output is greppable and log-friendly.

  This deliberately does NOT renew anything: renewal should be an explicit, reviewed action
  (and with no revocation in place, silently re-issuing certificates would widen the window
  in which a stolen key stays valid).
#>
if ($CheckExpiry) {
    Write-Host "=== Expiry check (warn threshold: $WarnDays days) ==="

    <#
      Parsing openssl's date needs care -- two traps found by actually running this:
        1. Format is `MMM d HH:mm:ss yyyy GMT` with a **two-space-padded day** for single
           digits ("Oct  9 ..."), which `[datetime]::Parse` rejects.
        2. `[datetime]::Parse` is **culture-sensitive**, and this machine is zh-CN, which
           cannot resolve the English month abbreviation "Oct" -- it throws
           "String was not recognized as a valid DateTime" even on valid input.
      So: collapse whitespace, drop the trailing GMT, and parse with an explicit format
      under InvariantCulture. AssumeUniversal+AdjustToUniversal is used because openssl
      always prints GMT; treating it as local time would shift the answer by 8 hours here.
    #>
    function ConvertFrom-OpenSslDate {
        param([string]$Raw)
        $body = (($Raw -replace '^notAfter=', '') -replace '\s+', ' ').Trim() -replace '\s*GMT\s*$', ''
        return [datetime]::ParseExact(
            $body,
            'MMM d HH:mm:ss yyyy',
            [System.Globalization.CultureInfo]::InvariantCulture,
            [System.Globalization.DateTimeStyles]::AssumeUniversal -bor [System.Globalization.DateTimeStyles]::AdjustToUniversal)
    }

    $nowUtc = (Get-Date).ToUniversalTime()
    $problems = 0
    $checked = 0

    # CA first: if the trust root expires, every leaf becomes unverifiable even if it is valid.
    foreach ($cert in @($caCrt)) {
        if (-not (Test-Path $cert)) { continue }
        $checked++
        $end = & $script:openssl x509 -in $cert -noout -enddate 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $end) {
            Write-Host ("  [x] {0,-24} UNREADABLE" -f (Split-Path $cert -Leaf))
            $problems++
            continue
        }
        $endDate = ConvertFrom-OpenSslDate $end
        $left = [int]($endDate - $nowUtc).TotalDays
        $flag = if ($left -lt 0) { '[x] EXPIRED ' } elseif ($left -le $WarnDays) { '[!] EXPIRING' } else { '[+] ok      ' }
        if ($left -le $WarnDays) { $problems++ }
        Write-Host ("  {0} {1,-24} {2,5} days left (until {3:yyyy-MM-dd})" -f `
            $flag, (Split-Path $cert -Leaf), $left, $endDate)
    }

    foreach ($svc in $services) {
        $cert = Join-Path $OutDir "$svc.crt"
        if (-not (Test-Path $cert)) {
            # Missing certificate is a real problem in check mode: the service cannot start.
            Write-Host ("  [x] {0,-24} MISSING" -f "$svc.crt")
            $problems++
            continue
        }
        $checked++
        $end = & $script:openssl x509 -in $cert -noout -enddate 2>$null
        if ($LASTEXITCODE -ne 0 -or -not $end) {
            Write-Host ("  [x] {0,-24} UNREADABLE" -f "$svc.crt")
            $problems++
            continue
        }
        $endDate = ConvertFrom-OpenSslDate $end
        $left = [int]($endDate - $nowUtc).TotalDays
        $flag = if ($left -lt 0) { '[x] EXPIRED ' } elseif ($left -le $WarnDays) { '[!] EXPIRING' } else { '[+] ok      ' }
        if ($left -le $WarnDays) { $problems++ }
        Write-Host ("  {0} {1,-24} {2,5} days left (until {3:yyyy-MM-dd})" -f `
            $flag, "$svc.crt", $left, $endDate)
    }

    Write-Host ''
    if ($problems -gt 0) {
        Write-Host "[x] $problems of $checked certificates need attention. Renew with -Force (and plan the rollout)." -ForegroundColor Red
        exit 1
    }
    Write-Host "[+] All $checked certificates have more than $WarnDays days left."
    exit 0
}

# ---------------------------------------------------------------------------
# 3. Private CA
# ---------------------------------------------------------------------------
<#
  The CA uses RSA-3072, not ECDSA: the CA key is the trust root and is only used when
  *signing* (never during a handshake), so its speed is irrelevant and the most portable
  algorithm wins. Leaf certificates use ECDSA P-256 because they are used in every single
  handshake -- ECDSA is markedly faster there and produces smaller certificates.

  CA validity is 3650 days: rotating the CA means re-issuing EVERY certificate, so it must be
  much longer than the leaf validity. Otherwise you hit "the leaf has not expired but the CA
  that signed it has", which surfaces as a chain-verification failure that is very hard to
  read because the leaf itself looks perfectly valid.
#>
if ((Test-Path $caKey) -and -not $Force) {
    Write-Host "[=] Reusing existing CA: $caCrt"
    Write-Host '    (pass -Force to rebuild the whole PKI; that invalidates every issued cert)'
} else {
    Write-Host '[+] Generating private CA (RSA-3072, 10 years)...'
    Invoke-OpenSsl -What 'CA generation' -Arguments @(
        'req', '-x509', '-newkey', 'rsa:3072', '-sha256', '-days', '3650', '-nodes',
        '-keyout', $caKey, '-out', $caCrt,
        '-subj', '/CN=tjxt-internal-ca/O=TJ_Project_Api/OU=Internal PKI',
        '-addext', 'basicConstraints=critical,CA:TRUE,pathlen:0',
        '-addext', 'keyUsage=critical,keyCertSign,cRLSign'
    )
    Write-Host "    -> $caCrt"
}
Write-Host ''

# ---------------------------------------------------------------------------
# 4. Leaf certificates
# ---------------------------------------------------------------------------
$extFile = Join-Path $OutDir '_leaf.ext'
$issued = @()
$skipped = @()

foreach ($svc in $services) {
    $key = Join-Path $OutDir "$svc.key"
    $csr = Join-Path $OutDir "$svc.csr"
    $crt = Join-Path $OutDir "$svc.crt"

    if ((Test-Path $crt) -and (Test-Path $key) -and -not $Force) {
        $skipped += $svc
        continue
    }

    <#
      extendedKeyUsage must contain BOTH serverAuth and clientAuth:
        * serverAuth -> this service acting as a SERVER (its HTTP port and gRPC port)
        * clientAuth -> the very same service acting as a CLIENT when it calls downstream
      Writing only serverAuth is the classic mTLS trap: plain TLS works fine, and the moment
      mTLS is switched on the handshake fails with a misleading "peer did not provide a
      certificate"-style message.
    #>
    @"
subjectAltName=DNS:$svc,DNS:$svc.tj-spring,DNS:localhost,IP:127.0.0.1
extendedKeyUsage=serverAuth,clientAuth
keyUsage=critical,digitalSignature,keyEncipherment
basicConstraints=critical,CA:FALSE
crlDistributionPoints=URI:file:///app/keys/internal-ca.crl
"@ | Set-Content -Path $extFile -Encoding ascii

    <#
      Two steps, and the second is NOT optional:

      1) ecparam -genkey writes a SEC1 key ("-----BEGIN EC PRIVATE KEY-----").
      2) pkcs8 -topk8 -nocrypt rewrites it as PKCS#8 ("-----BEGIN PRIVATE KEY-----").

      Spring Boot's `spring.ssl.bundle.pem.*.keystore.private-key` understands PKCS#8 only.
      Feed it a SEC1 key and startup dies with a "Could not load private key" /
      "neither RSA, DSA nor EC PrivateKey" style error, which reads like a path or password
      problem and sends you looking in entirely the wrong place. Verified the hard way.
    #>
    <#
      Elasticsearch 例外：用 RSA-2048 而不是 EC P-256。
      ES 的 TLS 对 EC 私钥的支持不像 RSA 那样稳妥，而证书生成失败在 ES 里表现为
      "启动时 TLS 初始化报错"，很容易被误判成配置问题。数据面其他两项（redis/rabbitmq）
      沿用 EC，业务服务也沿用 EC。
    #>
    if ($svc -eq 'elasticsearch') {
        Invoke-OpenSsl -What "$svc key generation (RSA)" -Arguments @(
            'genpkey', '-algorithm', 'RSA', '-pkeyopt', 'rsa_keygen_bits:2048', '-out', $key
        )
    } else {
        Invoke-OpenSsl -What "$svc key generation" -Arguments @(
            'ecparam', '-name', 'prime256v1', '-genkey', '-noout', '-out', $key
        )
        Invoke-OpenSsl -What "$svc PKCS#8 conversion" -Arguments @(
            'pkcs8', '-topk8', '-nocrypt', '-in', $key, '-out', "$key.p8"
        )
        Move-Item "$key.p8" $key -Force
    }

    Invoke-OpenSsl -What "$svc CSR" -Arguments @(
        'req', '-new', '-key', $key, '-out', $csr, '-subj', "/CN=$svc/O=TJ_Project_Api"
    )
    Invoke-OpenSsl -What "$svc signing" -Arguments @(
        'x509', '-req', '-in', $csr, '-CA', $caCrt, '-CAkey', $caKey, '-CAcreateserial',
        '-days', "$Days", '-sha256', '-extfile', $extFile, '-out', $crt
    )

    Remove-Item $csr -Force -ErrorAction SilentlyContinue
    $issued += $svc
}

Remove-Item $extFile -Force -ErrorAction SilentlyContinue
Remove-Item $script:errFile -Force -ErrorAction SilentlyContinue
Remove-Item (Join-Path $OutDir 'internal-ca.srl') -Force -ErrorAction SilentlyContinue

if ($issued.Count -gt 0) { Write-Host "[+] Issued $($issued.Count) certificate(s)" }
if ($skipped.Count -gt 0) { Write-Host "[=] Skipped $($skipped.Count) existing certificate(s)" }
Write-Host ''

# ---------------------------------------------------------------------------
# 5. Self-check
# ---------------------------------------------------------------------------
<#
  Why a self-check is not optional: "the generator exited 0" and "the certificates actually
  work" are different claims. Each certificate is verified for:
    * chain verification against the CA
    * SAN completeness (a missing localhost breaks host-mode debugging)
    * EKU both serverAuth+clientAuth (a missing clientAuth breaks mTLS)
    * PKCS#8 private key header (a SEC1 key breaks Spring Boot startup)
  Anything wrong fails HERE, instead of surfacing as a handshake error once services start.
#>
Write-Host '=== Self-check ==='
$bad = @()
foreach ($svc in $services) {
    $crt = Join-Path $OutDir "$svc.crt"
    $key = Join-Path $OutDir "$svc.key"
    if (-not (Test-Path $crt)) { $bad += "$svc : certificate missing"; continue }
    if (-not (Test-Path $key)) { $bad += "$svc : private key missing"; continue }

    $verify = & $script:openssl verify -CAfile $caCrt $crt 2>&1 | Out-String
    if ($verify -notmatch 'OK') { $bad += "$svc : chain verification failed -> $verify"; continue }

    $text = & $script:openssl x509 -in $crt -noout -text 2>&1 | Out-String
    if ($text -notmatch 'DNS:localhost')                 { $bad += "$svc : SAN missing localhost" }
    if ($text -notmatch 'IP Address:127\.0\.0\.1')       { $bad += "$svc : SAN missing 127.0.0.1" }
    if ($text -notmatch 'TLS Web Client Authentication') { $bad += "$svc : EKU missing clientAuth" }
    if ($text -notmatch 'TLS Web Server Authentication') { $bad += "$svc : EKU missing serverAuth" }

    $keyHead = (Get-Content $key -Encoding UTF8 -TotalCount 1)
    if ($keyHead -notmatch 'BEGIN PRIVATE KEY') {
        $bad += "$svc : private key is not PKCS#8 (got '$keyHead'); Spring Boot cannot load it"
    }
}

if ($bad.Count -gt 0) {
    Write-Host ''
    Write-Host '[x] Self-check FAILED:' -ForegroundColor Red
    $bad | ForEach-Object { Write-Host "    - $_" -ForegroundColor Red }
    exit 1
}

Write-Host "[+] All $($services.Count) certificates verified: chain OK, SAN/EKU complete, keys are PKCS#8"

Write-Host ''
Write-Host '=== Sample: auth-service ==='
& $script:openssl x509 -in (Join-Path $OutDir 'auth-service.crt') -noout `
    -subject -issuer -dates -ext subjectAltName,extendedKeyUsage

Write-Host ''
Write-Host '=== CA ==='
& $script:openssl x509 -in $caCrt -noout -subject -dates

# ---------------------------------------------------------------------------
# 6. Next steps
# ---------------------------------------------------------------------------
Write-Host ''
Write-Host '=== Next steps ==='
Write-Host '  1) Do NOT commit these files (docker/tls/ is gitignored)'
Write-Host '  2) Enable TLS in Nacos: set the ssl switches + certificate paths'
Write-Host '  3) truststore = internal-ca.crt ; keystore = <svc>.crt + <svc>.key (PKCS#8)'
Write-Host ''
Write-Host '  WARNING: internal-ca.key is the trust root. If it leaks, anyone can issue'
Write-Host '           certificates that your services will trust. Move it out of the working'
Write-Host '           directory after issuing (or keep it in Vault/KMS) in production.'
