param(
    [switch]$Secure,
    [switch]$MtlsVerify,
    [switch]$Volumes,
    [switch]$RemoveOrphans
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$dockerRoot = Join-Path $repoRoot 'docker'

if ($MtlsVerify -and -not $Secure) {
    throw '-MtlsVerify 需要同时启用 -Secure。'
}

$composeFiles = @(
    (Join-Path $dockerRoot 'docker-compose.yaml')
)
if ($Secure) {
    $composeFiles += Join-Path $dockerRoot 'docker-compose.secure.yaml'
}
if ($MtlsVerify) {
    $composeFiles += Join-Path $dockerRoot 'docker-compose.mtls-verify.yaml'
}

$composeArgs = [System.Collections.Generic.List[string]]::new()
foreach ($file in $composeFiles) {
    $composeArgs.Add('-f')
    $composeArgs.Add($file)
}
$composeArgs.Add('down')
if ($Volumes) {
    $composeArgs.Add('--volumes')
}
if ($RemoveOrphans) {
    $composeArgs.Add('--remove-orphans')
}

Push-Location $dockerRoot
try {
    & docker compose @composeArgs
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose down 失败，退出码 $LASTEXITCODE。"
    }
} finally {
    Pop-Location
}

if ($Volumes) {
    Write-Host '本地容器和数据卷已删除。'
} else {
    Write-Host '本地容器已停止，数据卷已保留。'
}
