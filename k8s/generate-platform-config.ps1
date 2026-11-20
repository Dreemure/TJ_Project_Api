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

$nacosDirectory = Join-Path $repoRoot 'docker/nacos'
$nacosFiles = @{}
Get-ChildItem $nacosDirectory -File |
    Where-Object {
        $_.Extension -in @('.yaml', '.json', '.ps1') -and
        $_.Name -notlike 'application*'
    } |
    ForEach-Object {
        $nacosFiles[$_.Name] = Get-Content -Raw -Encoding utf8 $_.FullName
    }

# A Nacos instance can advertise a Pod IP, whereas the service certificate
# identifies its Kubernetes Service. Use the Service DNS name for gateway
# traffic and let Kubernetes select a ready backend.
$gatewayConfig = $nacosFiles['gateway-service.yaml'] -replace "`r`n", "`n"
$routePattern = '(?m)^([ \t]+)uri: lb://([a-z0-9-]+)(?:[ \t]+#.*)?\n\1predicates: \[Path=(/[a-z0-9-]+)/\*\*\](?:[ \t]+#.*)?$'
$swaggerRoutes = [ordered]@{}
$gatewayConfig = [regex]::Replace($gatewayConfig, $routePattern, {
    param($route)

    $indent = $route.Groups[1].Value
    $service = $route.Groups[2].Value
    $prefix = $route.Groups[3].Value
    $serviceConfig = $nacosFiles["$service.yaml"]
    $port = [regex]::Match($serviceConfig, '(?m)^server:\r?\n  port: ([0-9]+)\s*$')
    if (-not $port.Success) {
        throw "Cannot find the HTTP port for $service in its Nacos configuration."
    }
    if (-not $swaggerRoutes.Contains($service)) {
        $swaggerRoutes[$service] = $prefix
    }
    return "${indent}uri: https://${service}:$($port.Groups[1].Value)`n${indent}predicates: [Path=$prefix/**]"
})
if ($swaggerRoutes.Count -eq 0 -or $gatewayConfig -match '(?m)^[ \t]+uri: lb://') {
    throw 'Some Nacos gateway routes could not be converted to Kubernetes Service URLs.'
}

# Knife4j's automatic aggregation only considers lb:// routes.
$swaggerConfig = foreach ($service in $swaggerRoutes.Keys) {
    $prefix = $swaggerRoutes[$service]
    "      - name: $service"
    "        service-name: $service"
    "        url: $prefix/v3/api-docs"
    "        context-path: $prefix"
}
$knife4jConfig = "knife4j:`n  gateway:`n    enabled: true`n    strategy: manual`n    routes:`n" + ($swaggerConfig -join "`n")
$gatewayConfig = $gatewayConfig -replace '(?m)^knife4j:\n(?:[ \t]+[^\n]*\n)+', ($knife4jConfig + "`n")
$nacosFiles['gateway-service.yaml'] = $gatewayConfig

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
    (New-ConfigMapDocument -Name 'nacos-config-source' -Files $nacosFiles),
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
