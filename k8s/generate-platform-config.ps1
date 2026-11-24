[CmdletBinding()]
param([string]$MpApiProject)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not $MpApiProject) {
    $mpCandidates = @(
        (Join-Path $repoRoot 'TJ_Project_Mp_Api')
        (Join-Path (Split-Path -Parent $repoRoot) 'TJ_Project_Mp_Api')
    )
    $MpApiProject = $mpCandidates | Where-Object {
        Test-Path (Join-Path $_ 'db/migrations/001_mp_tables.sql') -PathType Leaf
    } | Select-Object -First 1
}
if (-not $MpApiProject) {
    throw '找不到小程序 API 的数据库迁移文件。请检出 TJ_Project_Mp_Api，或通过 -MpApiProject 指定项目目录。'
}
$mpDbInitPath = Join-Path $MpApiProject 'db/migrations/001_mp_tables.sql'
if (-not (Test-Path -LiteralPath $mpDbInitPath -PathType Leaf)) {
    throw "找不到小程序 API 的数据库迁移文件 $mpDbInitPath"
}

function ConvertTo-YamlBlock {
    param([Parameter(Mandatory)][AllowEmptyString()][string]$Text)

    $normalized = $Text -replace "`r`n", "`n"
    $lines = $normalized -split "`n"
    return (($lines | ForEach-Object {
        if ($_ -eq '') { '' } else { "    $_" }
    }) -join "`n")
}

function New-ConfigMapDocument {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][hashtable]$Files
    )

    $entries = foreach ($key in ($Files.Keys | Sort-Object)) {
        "  ${key}: |-"
        ConvertTo-YamlBlock -Text $Files[$key]
    }

    return @"
apiVersion: v1
kind: ConfigMap
metadata:
  name: $Name
  labels:
    app.kubernetes.io/part-of: tj
data:
$($entries -join "`n")
"@
}

function Split-SqlChunks {
    param(
        [Parameter(Mandatory)][string]$Text,
        [int]$MaxChars = 150000
    )

    $normalized = $Text -replace "`r`n", "`n"
    $lines = $normalized -split "`n"
    $chunks = [System.Collections.Generic.List[string]]::new()
    $current = [System.Text.StringBuilder]::new()
    $currentDatabaseStatement = $null

    foreach ($line in $lines) {
        [void]$current.AppendLine($line)
        if ($line -match '^\s*USE\s+') {
            $currentDatabaseStatement = $line
        }
        $trimmed = $line.TrimEnd()
        if ($current.Length -ge $MaxChars -and $trimmed.EndsWith(';')) {
            $chunks.Add($current.ToString())
            [void]$current.Clear()
            [void]$current.AppendLine('SET NAMES utf8mb4;')
            if ($currentDatabaseStatement) {
                [void]$current.AppendLine($currentDatabaseStatement)
            }
        }
    }
    if ($current.Length -gt 0) {
        $chunks.Add($current.ToString())
    }
    return $chunks
}

# ===========================================================================
# Nacos 配置**不在本脚本里生成**。
#
# 它有自己的唯一事实来源和生成器：docker/nacos/ → scripts/generate-nacos-configmap.mjs
#   - 本脚本产出的 platform-config.yaml 只负责 SQL / canal / seata / elasticsearch 等
#     "与 Nacos 无关"的 ConfigMap；
#   - Nacos 的 ConfigMap 在 k8s/infra/nacos-config-source.yaml，由上面的 Script 单独生成，
#     因为 k8s 版还要把网关路由从 lb:// 改写成 https://服务名:端口（Pod IP 不在证书 SAN 里）。
#     CI 用 `node scripts/generate-nacos-configmap.mjs --check` 卡住漂移。
#
# 所以改完 docker/nacos/ 下的配置后，记得跑一次 Node 生成器，而**不是**只跑本脚本。
# ===========================================================================

$schemaChunks = Split-SqlChunks -Text (Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/schema.sql'))
$databaseInitDocuments = for ($i = 0; $i -lt $schemaChunks.Count; $i++) {
    New-ConfigMapDocument -Name ("database-init-sql-{0:D2}" -f ($i + 1)) -Files @{
        (("01-schema-{0:D2}.sql" -f ($i + 1))) = $schemaChunks[$i]
    }
}

$documents = @(
    $databaseInitDocuments
    (New-ConfigMapDocument -Name 'mp-db-init' -Files @{
        '001_mp_tables.sql' = Get-Content -Raw -Encoding utf8 $mpDbInitPath
    }),
    (New-ConfigMapDocument -Name 'seata-config' -Files @{
        'application.yml' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/seata/application.yml')
    }),
    (New-ConfigMapDocument -Name 'canal-server-config' -Files @{
        'instance.properties' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/canal/example/instance.properties')
        'logback.xml' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/canal/logback.xml')
    }),
    (New-ConfigMapDocument -Name 'canal-adapter-config' -Files @{
        'application.yml' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/canal-adapter/application.yaml')
        'logback.xml' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/canal-adapter/logback.xml')
    }),
    (New-ConfigMapDocument -Name 'canal-adapter-es7' -Files @{
        'course.yml' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/canal-adapter/es7/course.yml')
    }),
    (New-ConfigMapDocument -Name 'elasticsearch-init' -Files @{
        'init-course-index.ps1' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/elasticsearch/init-course-index.ps1')
    }),
    (New-ConfigMapDocument -Name 'database-init-nacos-seata' -Files @{
        '99-nacos-seata.sql' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/nacos-seata.sql')
    }),
    (New-ConfigMapDocument -Name 'db-service-users' -Files @{
        'init-service-users.sh' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'docker/mysql/init-service-users.sh')
        '001-course-evaluation-replies.sql' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/migrations/001-course-evaluation-replies.sql')
        '002-order-course-names.sql' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/migrations/002-order-course-names.sql')
        '003-today-metrics.sql' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/migrations/003-today-metrics.sql')
        '004-dashboard-metrics.sql' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/migrations/004-dashboard-metrics.sql')
    })
)

$outputPath = Join-Path $PSScriptRoot 'infra/platform-config.yaml'
$content = ($documents -join "`n---`n") + "`n"
[System.IO.File]::WriteAllText($outputPath, $content, [System.Text.UTF8Encoding]::new($false))
Write-Host "Generated $outputPath"
