param(
    [switch]$Force
)

# 兼容旧入口。新代码和文档使用 docker/scripts/generate-local-security.ps1。
& (Join-Path $PSScriptRoot 'scripts/generate-local-security.ps1') -Force:$Force
exit $LASTEXITCODE
