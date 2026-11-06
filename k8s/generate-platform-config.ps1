$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot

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

function New-SecretDocument {
    param(
        [Parameter(Mandatory)][string]$Name,
        [Parameter(Mandatory)][hashtable]$Values
    )

    $entries = foreach ($key in ($Values.Keys | Sort-Object)) {
        "  ${key}: |-"
        ConvertTo-YamlBlock -Text ([string]$Values[$key])
    }

    return @"
apiVersion: v1
kind: Secret
metadata:
  name: $Name
  labels:
    app.kubernetes.io/part-of: tj
type: Opaque
stringData:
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

$schemaChunks = Split-SqlChunks -Text (Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'db/schema.sql'))
$databaseInitDocuments = for ($i = 0; $i -lt $schemaChunks.Count; $i++) {
    New-ConfigMapDocument -Name ("database-init-sql-{0:D2}" -f ($i + 1)) -Files @{
        (("01-schema-{0:D2}.sql" -f ($i + 1))) = $schemaChunks[$i]
    }
}

$mpDbInitPath = Join-Path $repoRoot 'TJ_Project_Mp_Api/db/migrations/001_mp_tables.sql'
$mpDbDocuments = if (Test-Path $mpDbInitPath) {
    @(New-ConfigMapDocument -Name 'mp-db-init' -Files @{
        '001_mp_tables.sql' = Get-Content -Raw -Encoding utf8 $mpDbInitPath
    })
} else {
    @(New-ConfigMapDocument -Name 'mp-db-init' -Files @{
        '001_mp_tables.sql' = 'SELECT 1;'
    })
}

$documents = @(
    $databaseInitDocuments
    $mpDbDocuments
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
    }),
    (New-SecretDocument -Name 'mp-api-secret' -Values @{
        JWT_SECRET = 'mp-dev-only-change-me-3e9f98a945c141189560e775ae3098f5'
        MYSQL_PASSWORD = 'root'
        REDIS_PASSWORD = ''
        WX_MINIAPP_APPID = ''
        WX_MINIAPP_SECRET = ''
    }),
    (New-SecretDocument -Name 'gateway-signing-key' -Values @{
        'private_key.pem' = Get-Content -Raw -Encoding utf8 (Join-Path $repoRoot 'tj-auth/src/main/resources/keys/private_key.pem')
    })
)

$outputPath = Join-Path $PSScriptRoot 'infra/platform-config.yaml'
$content = ($documents -join "`n---`n") + "`n"
[System.IO.File]::WriteAllText($outputPath, $content, [System.Text.UTF8Encoding]::new($false))
Write-Host "Generated $outputPath"
