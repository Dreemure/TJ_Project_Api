#Requires -Version 5.1
<#
.SYNOPSIS
    Rotate the tj-auth JWT RSA signing key pair and print the Secret / config commands.

.DESCRIPTION
    Generates a fresh RSA-2048 key pair for tj-auth:
      jwt-private.pem      PKCS#8 private key (BEGIN PRIVATE KEY)
      jwt-public.pem       X.509 public key   (BEGIN PUBLIC KEY)
      jwt-public-old.pem   the public key that was active before this run

    The old public key is the "previous" key used during the dual-key window so
    that refresh tokens issued by the old key keep working. Nothing in the
    cluster is touched: the script only writes files and prints the commands to
    update the Secret, the deployment env var and the auth rollout.

    Refuses to overwrite existing files unless -Force is given. With -Force the
    currently active public key is first copied to jwt-public-old.pem (an
    already existing jwt-public-old.pem is archived with a timestamp suffix).

    Run -DryRun first to review the plan. See docs/security/key-rotation.md for the full
    drill, verification, rollback and cleanup procedure.

.PARAMETER OutDir
    Directory that receives the PEM files. Defaults to <repo>/docker/keys.
    Relative paths are resolved against the current location.

.PARAMETER DryRun
    Print what would happen without creating directories or writing any file.

.PARAMETER Force
    Allow overwriting existing key files (the old public key is preserved as
    described above).

.EXAMPLE
    ./scripts/rotate-jwt-keys.ps1 -DryRun

.EXAMPLE
    ./scripts/rotate-jwt-keys.ps1 -OutDir ./docker/keys -Force

.NOTES
    Companion document: docs/security/key-rotation.md
    Targets Windows PowerShell 5.1 and PowerShell 7+.
#>
[CmdletBinding()]
param(
    [string]$OutDir,
    [switch]$DryRun,
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version 2.0

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) {
    $OutDir = Join-Path $repoRoot 'docker/keys'
}
elseif (-not [System.IO.Path]::IsPathRooted($OutDir)) {
    $OutDir = $PSCmdlet.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutDir)
}
$OutDir = [System.IO.Path]::GetFullPath($OutDir)

$privatePath  = Join-Path $OutDir 'jwt-private.pem'
$publicPath   = Join-Path $OutDir 'jwt-public.pem'
$oldPublicPath = Join-Path $OutDir 'jwt-public-old.pem'
$targets = @($privatePath, $publicPath, $oldPublicPath)

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

function Format-RepoPath {
    param([string]$Path)
    $prefix = $repoRoot.TrimEnd('\', '/') + [System.IO.Path]::DirectorySeparatorChar
    if ($Path.StartsWith($prefix, [System.StringComparison]::OrdinalIgnoreCase)) {
        return $Path.Substring($prefix.Length)
    }
    return $Path
}

function New-Utf8NoBom {
    return New-Object System.Text.UTF8Encoding($false)
}

function ConvertTo-Pem {
    param(
        [byte[]]$Der,
        [string]$Label
    )
    $base64 = [System.Convert]::ToBase64String($Der)
    $builder = New-Object System.Text.StringBuilder
    [void]$builder.Append("-----BEGIN $Label-----$([Environment]::NewLine)")
    for ($offset = 0; $offset -lt $base64.Length; $offset += 64) {
        $count = [System.Math]::Min(64, $base64.Length - $offset)
        [void]$builder.Append($base64.Substring($offset, $count))
        [void]$builder.Append([Environment]::NewLine)
    }
    [void]$builder.Append("-----END $Label-----$([Environment]::NewLine)")
    return $builder.ToString()
}

function Test-PemFile {
    param(
        [string]$Path,
        [string]$Label,
        [byte[]]$ExpectedDer
    )
    $text = [System.IO.File]::ReadAllText($Path)
    $escaped = [System.Text.RegularExpressions.Regex]::Escape($Label)
    $pattern = "(?s)-----BEGIN $escaped-----\r?\n(?<body>[A-Za-z0-9+/=\r\n]+)-----END $escaped-----"
    $match = [System.Text.RegularExpressions.Regex]::Match($text, $pattern)
    if (-not $match.Success) {
        throw "PEM structure check failed for $Path (missing $Label armor)"
    }
    $base64 = ($match.Groups['body'].Value -replace '\s', '')
    try {
        $der = [System.Convert]::FromBase64String($base64)
    }
    catch {
        throw "PEM base64 check failed for $Path"
    }
    if ([System.Convert]::ToBase64String($der) -ne [System.Convert]::ToBase64String($ExpectedDer)) {
        throw "PEM DER check failed for $Path (content differs from generated key)"
    }
    return $der
}

# --- Minimal DER encoding (only needed on PowerShell 5.1 / .NET Framework) ---

function Write-DerLength {
    param(
        [System.IO.MemoryStream]$Stream,
        [int]$Length
    )
    if ($Length -lt 0x80) {
        $Stream.WriteByte([byte]$Length)
    }
    elseif ($Length -le 0xFF) {
        $Stream.WriteByte(0x81)
        $Stream.WriteByte([byte]$Length)
    }
    elseif ($Length -le 0xFFFF) {
        $Stream.WriteByte(0x82)
        $Stream.WriteByte([byte](($Length -shr 8) -band 0xFF))
        $Stream.WriteByte([byte]($Length -band 0xFF))
    }
    else {
        $Stream.WriteByte(0x83)
        $Stream.WriteByte([byte](($Length -shr 16) -band 0xFF))
        $Stream.WriteByte([byte](($Length -shr 8) -band 0xFF))
        $Stream.WriteByte([byte]($Length -band 0xFF))
    }
}

function New-DerElement {
    param(
        [byte]$Tag,
        [byte[]]$Content
    )
    $stream = New-Object System.IO.MemoryStream
    $stream.WriteByte($Tag)
    Write-DerLength -Stream $stream -Length $Content.Length
    if ($Content.Length -gt 0) {
        $stream.Write($Content, 0, $Content.Length)
    }
    return ,$stream.ToArray()
}

function Join-DerBytes {
    param([byte[][]]$Chunks)
    $stream = New-Object System.IO.MemoryStream
    foreach ($chunk in $Chunks) {
        if ($chunk.Length -gt 0) {
            $stream.Write($chunk, 0, $chunk.Length)
        }
    }
    return ,$stream.ToArray()
}

function New-DerSequence {
    param([byte[]]$Content)
    return ,(New-DerElement -Tag 0x30 -Content $Content)
}

function New-DerInteger {
    param([byte[]]$Value)
    $start = 0
    while ($start -lt ($Value.Length - 1) -and $Value[$start] -eq 0) {
        $start++
    }
    $contentStream = New-Object System.IO.MemoryStream
    if (($Value[$start] -band 0x80) -ne 0) {
        $contentStream.WriteByte(0)
    }
    $contentStream.Write($Value, $start, $Value.Length - $start)
    return ,(New-DerElement -Tag 0x02 -Content $contentStream.ToArray())
}

function ConvertTo-Pkcs8Der {
    param([System.Security.Cryptography.RSAParameters]$Parameters)

    $zero = New-DerInteger -Value ([byte[]]@(0))
    $version = New-DerInteger -Value ([byte[]]@(0))
    $modulus = New-DerInteger -Value $Parameters.Modulus
    $exponent = New-DerInteger -Value $Parameters.Exponent
    $d = New-DerInteger -Value $Parameters.D
    $p = New-DerInteger -Value $Parameters.P
    $q = New-DerInteger -Value $Parameters.Q
    $dp = New-DerInteger -Value $Parameters.DP
    $dq = New-DerInteger -Value $Parameters.DQ
    $inverseQ = New-DerInteger -Value $Parameters.InverseQ

    $pkcs1 = New-DerSequence -Content (Join-DerBytes @($zero, $modulus, $exponent, $d, $p, $q, $dp, $dq, $inverseQ))
    $nullElement = New-DerElement -Tag 0x05 -Content ([byte[]]@())
    $rsaOid = [byte[]]@(0x06, 0x09, 0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x01)
    $algorithm = New-DerSequence -Content (Join-DerBytes @($rsaOid, $nullElement))
    $privateKey = New-DerElement -Tag 0x04 -Content $pkcs1
    return ,(New-DerSequence -Content (Join-DerBytes @($version, $algorithm, $privateKey)))
}

function ConvertTo-SpkiDer {
    param([System.Security.Cryptography.RSAParameters]$Parameters)

    $rsaOid = [byte[]]@(0x06, 0x09, 0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x01)
    $nullElement = New-DerElement -Tag 0x05 -Content ([byte[]]@())
    $algorithm = New-DerSequence -Content (Join-DerBytes @($rsaOid, $nullElement))
    $modulus = New-DerInteger -Value $Parameters.Modulus
    $exponent = New-DerInteger -Value $Parameters.Exponent
    $rsaPublicKey = New-DerSequence -Content (Join-DerBytes @($modulus, $exponent))
    $bitString = New-DerElement -Tag 0x03 -Content (Join-DerBytes @([byte[]]@(0), $rsaPublicKey))
    return ,(New-DerSequence -Content (Join-DerBytes @($algorithm, $bitString)))
}

# ---------------------------------------------------------------------------
# Plan / conflict handling
# ---------------------------------------------------------------------------

$existingTargets = @($targets | Where-Object { Test-Path -LiteralPath $_ })

Write-Host "[rotate-jwt-keys] repo:    $repoRoot"
Write-Host "[rotate-jwt-keys] out dir: $(Format-RepoPath $OutDir)"
Write-Host "[rotate-jwt-keys] mode:    $(if ($DryRun) { 'DryRun (no files written)' } else { 'apply' })"

if ($DryRun) {
    Write-Host ''
    Write-Host 'Plan:'
    if ($existingTargets.Count -eq 0) {
        Write-Host '  1. Generate RSA-2048 key pair (no previous key exists, so jwt-public-old.pem will not be created).'
        Write-Host '  2. Write jwt-private.pem (PKCS#8) and jwt-public.pem (X.509).'
    }
    else {
        Write-Host "  Existing files: $($existingTargets.Count)"
        foreach ($path in $existingTargets) {
            Write-Host "    - $(Format-RepoPath $path)"
        }
        if ($Force) {
            Write-Host '  1. Copy the current jwt-public.pem to jwt-public-old.pem.'
            if (Test-Path -LiteralPath $oldPublicPath) {
                Write-Host '     (an existing jwt-public-old.pem will be archived with a timestamp suffix first)'
            }
            Write-Host '  2. Generate RSA-2048 key pair, overwrite jwt-private.pem / jwt-public.pem.'
        }
        else {
            Write-Host ''
            Write-Host 'Result: a real run would REFUSE to overwrite the files above. Re-run with -Force to proceed.'
            Write-Host '        -Force keeps the previously active public key as jwt-public-old.pem.'
        }
    }
    Write-Host ''
    Write-Host 'After a real run, follow docs/security/key-rotation.md:'
    Write-Host '  - update the gateway-signing-key Secret with the new private/public key and previous_public_key.pem'
    Write-Host '  - sync gateway-jwt-*.pem before rerunning k8s/generate-security-secrets.ps1'
    Write-Host '  - unset/keep TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH during the dual-key window'
    Write-Host '  - rolling-restart auth-service and verify /v2/jwks returns both keys'
    exit 0
}

if ($existingTargets.Count -gt 0 -and -not $Force) {
    Write-Host ''
    Write-Host 'Refusing to overwrite existing key files:' -ForegroundColor Yellow
    foreach ($path in $existingTargets) {
        Write-Host "  - $(Format-RepoPath $path)" -ForegroundColor Yellow
    }
    Write-Host 'Re-run with -Force to generate a new pair (the currently active public key is kept as jwt-public-old.pem).' -ForegroundColor Yellow
    exit 1
}

if (-not (Test-Path -LiteralPath $OutDir)) {
    New-Item -ItemType Directory -Path $OutDir -Force | Out-Null
}

# Archive an older jwt-public-old.pem before it gets replaced, so a second
# rotation does not silently lose the key that was used two rotations ago.
$archivedOldPath = $null
if ($Force -and (Test-Path -LiteralPath $publicPath)) {
    if (Test-Path -LiteralPath $oldPublicPath) {
        $archivedOldPath = Join-Path $OutDir ("jwt-public-old.{0}.pem" -f (Get-Date -Format 'yyyyMMdd-HHmmss'))
        Copy-Item -LiteralPath $oldPublicPath -Destination $archivedOldPath -Force
    }
    Copy-Item -LiteralPath $publicPath -Destination $oldPublicPath -Force
}

# ---------------------------------------------------------------------------
# Generate the key pair
# ---------------------------------------------------------------------------

$modernExport = ($null -ne ([System.Security.Cryptography.RSA].GetMethod('ExportPkcs8PrivateKey'))) -and
                ($null -ne ([System.Security.Cryptography.RSA].GetMethod('ExportSubjectPublicKeyInfo')))

if ($modernExport) {
    $rsa = [System.Security.Cryptography.RSA]::Create()
    $rsa.KeySize = 2048
}
else {
    # RSACryptoServiceProvider on .NET Framework only accepts the size in its constructor.
    $rsa = New-Object System.Security.Cryptography.RSACryptoServiceProvider(2048)
}
try {

    $challenge = [System.Text.Encoding]::UTF8.GetBytes('tj-jwt-rotation-key-check')
    if ($modernExport) {
        $signature = $rsa.SignData($challenge,
            [System.Security.Cryptography.HashAlgorithmName]::SHA256,
            [System.Security.Cryptography.RSASignaturePadding]::Pkcs1)
        if (-not $rsa.VerifyData($challenge, $signature,
                [System.Security.Cryptography.HashAlgorithmName]::SHA256,
                [System.Security.Cryptography.RSASignaturePadding]::Pkcs1)) {
            throw 'Generated RSA key pair failed the sign/verify self-check'
        }
        $privateDer = $rsa.ExportPkcs8PrivateKey()
        $publicDer = $rsa.ExportSubjectPublicKeyInfo()
    }
    else {
        # Windows PowerShell 5.1: RSA.Export*Pem does not exist, build DER by hand.
        $signature = $rsa.SignData($challenge, 'SHA256')
        if (-not $rsa.VerifyData($challenge, 'SHA256', $signature)) {
            throw 'Generated RSA key pair failed the sign/verify self-check'
        }
        $parameters = $rsa.ExportParameters($true)
        $privateDer = ConvertTo-Pkcs8Der -Parameters $parameters
        $publicDer = ConvertTo-SpkiDer -Parameters $parameters
    }
}
finally {
    $rsa.Dispose()
}

$privatePem = ConvertTo-Pem -Der $privateDer -Label 'PRIVATE KEY'
$publicPem = ConvertTo-Pem -Der $publicDer -Label 'PUBLIC KEY'

# Write via temp files in the same directory, then move into place.
$suffix = ".tmp-$PID"
$tempPrivate = $privatePath + $suffix
$tempPublic = $publicPath + $suffix
$utf8 = New-Utf8NoBom
try {
    [System.IO.File]::WriteAllText($tempPrivate, $privatePem, $utf8)
    [System.IO.File]::WriteAllText($tempPublic, $publicPem, $utf8)
    # Validate the encoded PEM on the temp copies before replacing the live keys:
    # a broken encode must fail here, not after the old key pair is gone.
    $null = Test-PemFile -Path $tempPrivate -Label 'PRIVATE KEY' -ExpectedDer $privateDer
    $null = Test-PemFile -Path $tempPublic -Label 'PUBLIC KEY' -ExpectedDer $publicDer
    Move-Item -LiteralPath $tempPrivate -Destination $privatePath -Force
    Move-Item -LiteralPath $tempPublic -Destination $publicPath -Force
}
finally {
    Remove-Item -LiteralPath $tempPrivate -Force -ErrorAction SilentlyContinue
    Remove-Item -LiteralPath $tempPublic -Force -ErrorAction SilentlyContinue
}

# ---------------------------------------------------------------------------
# Verify what was written
# ---------------------------------------------------------------------------

$verifiedPrivateDer = Test-PemFile -Path $privatePath -Label 'PRIVATE KEY' -ExpectedDer $privateDer
$verifiedPublicDer = Test-PemFile -Path $publicPath -Label 'PUBLIC KEY' -ExpectedDer $publicDer
if ($verifiedPrivateDer.Length -lt 1000 -or $verifiedPublicDer.Length -lt 250) {
    throw 'PEM files are smaller than expected for an RSA-2048 key pair'
}

if ($modernExport) {
    $check = [System.Security.Cryptography.RSA]::Create()
    try {
        $read = 0
        $check.ImportPkcs8PrivateKey($privateDer, [ref]$read)
        if ($check.KeySize -ne 2048) {
            throw "Private key size is $($check.KeySize), expected 2048"
        }
        $read = 0
        $check.ImportSubjectPublicKeyInfo($publicDer, [ref]$read)
    }
    finally {
        $check.Dispose()
    }
}

$privateHash = (Get-FileHash -LiteralPath $privatePath -Algorithm SHA256).Hash
$publicHash = (Get-FileHash -LiteralPath $publicPath -Algorithm SHA256).Hash

if (Test-Path -LiteralPath $oldPublicPath) {
    $oldHash = (Get-FileHash -LiteralPath $oldPublicPath -Algorithm SHA256).Hash
    if ($oldHash -eq $publicHash) {
        throw 'New public key equals the previous public key; key generation is broken'
    }
}

Write-Host ''
Write-Host 'Generated key pair:'
Write-Host "  $(Format-RepoPath $privatePath)  sha256=$($privateHash.Substring(0, 16))"
Write-Host "  $(Format-RepoPath $publicPath)   sha256=$($publicHash.Substring(0, 16))"
if (Test-Path -LiteralPath $oldPublicPath) {
    $oldHash = (Get-FileHash -LiteralPath $oldPublicPath -Algorithm SHA256).Hash
    Write-Host "  $(Format-RepoPath $oldPublicPath) sha256=$($oldHash.Substring(0, 16))"
}
if ($archivedOldPath) {
    Write-Host "  archived previous jwt-public-old.pem -> $(Format-RepoPath $archivedOldPath)"
}
Write-Host '  PEM check: OK (PKCS#8 private / X.509 public, RSA-2048)'

$relPrivate = Format-RepoPath $privatePath
$relPublic = Format-RepoPath $publicPath
$relOld = Format-RepoPath $oldPublicPath
$hasOld = Test-Path -LiteralPath $oldPublicPath

Write-Host ''
Write-Host 'Next steps (see docs/security/key-rotation.md for the full drill):'
Write-Host ''
Write-Host '  1) Update the signing Secret.'
if ($hasOld) {
    Write-Host '     Keep previous_public_key.pem during the dual-key window:'
}
else {
    Write-Host '     No previous key exists in this directory (first deployment), so only the current keys are included:'
}
Write-Host "     kubectl -n tj create secret generic gateway-signing-key ``"
Write-Host "       --from-file=private_key.pem=`"$relPrivate`" ``"
Write-Host "       --from-file=public_key.pem=`"$relPublic`" ``"
if ($hasOld) {
    Write-Host "       --from-file=previous_public_key.pem=`"$relOld`" ``"
}
Write-Host '       --dry-run=client -o yaml | kubectl apply -f -'
Write-Host '     # Then sync gateway-jwt-private.pem / gateway-jwt-public.pem in the same directory:'
Write-Host '     # k8s/generate-security-secrets.ps1 reads those files and would otherwise restore old keys.'
Write-Host ''
Write-Host '  2) Point auth at the previous public key (this triggers a rollout):'
if ($hasOld) {
    Write-Host '     kubectl -n tj set env deployment/auth-service \'
    Write-Host '       TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH=file:/run/secrets/gateway-private-key/previous_public_key.pem'
    Write-Host '     # (or uncomment previous-public-key-path in the Nacos auth-service.yaml and use TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY)'
    Write-Host '     # If the env var is already present, use: kubectl -n tj rollout restart deployment/auth-service'
}
else {
    Write-Host '     # skipped: there is no jwt-public-old.pem yet; after this first deployment, the next rotation will create it.'
}
Write-Host ''
Write-Host '  3) Verify JWKS returns both keys during the window (port-forward in a separate terminal):'
Write-Host '     kubectl -n tj port-forward svc/auth-service 10011:10011'
Write-Host '     curl -s http://127.0.0.1:10011/v2/jwks'
Write-Host ''
if ($hasOld) {
    Write-Host '  4) After the window (refresh-ttl, 7d) remove the previous key:'
    Write-Host '     kubectl -n tj patch secret gateway-signing-key --type=json \'
    Write-Host '       -p=''[{"op":"remove","path":"/data/previous_public_key.pem"}]'''
    Write-Host '     kubectl -n tj set env deployment/auth-service TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH-'
    Write-Host '     kubectl -n tj rollout restart deployment/auth-service'
}
else {
    Write-Host '  4) Nothing to remove after the window; there is no previous key in this Secret update.'
}
