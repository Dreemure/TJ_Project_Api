<#
.SYNOPSIS
    在 GraalVM JDK 25 容器里执行 Maven（不修改宿主 JDK）。

.DESCRIPTION
    宿主 JDK 仍是 Microsoft OpenJDK 25；本脚本把源码、Maven 本地仓库和 Maven 发行版
    挂进 ghcr.io/graalvm/jdk-community:25 容器，用容器里的 GraalVM JDK 完成编译/测试。
    适合：验证 GraalVM 兼容性、尝试 JVMCI/Graal JIT、为将来 native-image 做准备。

.PARAMETER Dist
    Maven 发行版目录（需包含 bin/mvn）。默认取 ~/.m2/wrapper/dists 下最新的 apache-maven 目录。

.PARAMETER NoProxy
    不在容器里设置 host.docker.internal:7890 代理。

.EXAMPLE
    .\mvn-graalvm.ps1 -pl tj-common -am -DskipTests compile
    .\mvn-graalvm.ps1 -pl tj-auth -am test
#>
param(
    [string]$Dist,
    [switch]$NoProxy,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$MavenArgs
)

$ErrorActionPreference = 'Stop'

$repo = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
$settings = Join-Path $repo 'docker\maven-settings-docker.xml'
$m2repo = Join-Path $env:USERPROFILE '.m2repo'
$image = 'ghcr.io/graalvm/jdk-community:25'

if (-not $Dist) {
    $candidates = Get-ChildItem "$env:USERPROFILE\.m2\wrapper\dists\apache-maven-*" -Directory -ErrorAction SilentlyContinue |
        ForEach-Object { Get-ChildItem $_.FullName -Directory -ErrorAction SilentlyContinue } |
        Where-Object { Test-Path (Join-Path $_.FullName 'bin\mvn') } |
        Sort-Object LastWriteTime -Descending
    if (-not $candidates) { throw '找不到 Maven 发行版，请用 -Dist 指定包含 bin/mvn 的目录' }
    $Dist = $candidates[0].FullName
}

if (-not (Test-Path (Join-Path $Dist 'bin\mvn'))) { throw "Maven 发行版无效：$Dist" }
if (-not (Test-Path $settings)) { throw "缺少容器 Maven 配置：$settings" }

$mounts = @(
    '-v', "${repo}:/workspace",
    '-v', "${m2repo}:/root/.m2/repository",
    '-v', "${settings}:/root/.m2/settings.xml:ro",
    '-v', "${Dist}:/opt/maven:ro"
)
$envArgs = @('-e', 'JDK_JAVA_OPTIONS=-XX:+EnableDynamicAgentLoading -Djdk.attach.allowAttachSelf=true')
if (-not $NoProxy) {
    $envArgs += @(
        '-e', 'HTTP_PROXY=http://host.docker.internal:7890',
        '-e', 'HTTPS_PROXY=http://host.docker.internal:7890',
        '-e', 'NO_PROXY=localhost,127.0.0.1'
    )
}

Write-Host "[mvn-graalvm] image : $image"
Write-Host "[mvn-graalvm] dist  : $Dist"
Write-Host "[mvn-graalvm] args  : $($MavenArgs -join ' ')"

docker run --rm -w /workspace @mounts @envArgs $image /opt/maven/bin/mvn -s /root/.m2/settings.xml @MavenArgs
exit $LASTEXITCODE
