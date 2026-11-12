param(
    [string]$Server = "http://127.0.0.1:8848",
    [string]$Username = "nacos",
    [string]$Password = "nacos",
    [string]$Namespace = "public",
    [string]$Group = "DEFAULT_GROUP",
    # 等待 Nacos 就绪的最长秒数。容器里由 compose 拉起时 Nacos 与 init 几乎同时启动，
    # 上一版脚本没有等待逻辑，直接 POST /nacos/v1/auth/login 撞上 "Connection refused"，
    # 而且 compose 的 entrypoint 没开 set -e，失败被吞掉、容器以 0 退出。
    [int]$WaitSeconds = 240
)

$ErrorActionPreference = "Stop"

# ---------------------------------------------------------------------------
# 本脚本针对 Nacos 3.x 编写。
#   Nacos 2.x: POST /nacos/v1/cs/configs   (tenant / group / content 作为表单参数)
#   Nacos 3.x: POST /nacos/v3/admin/cs/config (namespaceId / groupName / content)
#   Spring Cloud Alibaba 2025.1.0.0 自带 nacos-client 3.1.1，服务端必须为 Nacos 3.1.1。
# ---------------------------------------------------------------------------

# ---------------------------------------------------------------------------
# 就绪探测。
#   Nacos 3.x 已下线 /nacos/v1/console/health/readiness（返回 410 Gone），
#   可用的探针是 /nacos/v1/ns/operator/metrics -> {"status":"UP"}。
#   注意：该接口返回 UP 之后，鉴权模块仍可能尚未初始化完成，所以登录也要重试。
# ---------------------------------------------------------------------------
function Wait-NacosReady([string]$Base, [int]$TimeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $last = "no attempt"
    while ((Get-Date) -lt $deadline) {
        try {
            $metrics = Invoke-RestMethod -Method Get -Uri "$Base/nacos/v1/ns/operator/metrics" -TimeoutSec 5
            if ($metrics.status -eq "UP") {
                Write-Host "Nacos is ready at $Base (operator/metrics: status=UP)."
                return
            }
            $last = "status=$($metrics.status)"
        } catch {
            $last = $_.Exception.Message
        }
        Start-Sleep -Seconds 3
    }
    throw "Nacos at $Base was not ready within ${TimeoutSeconds}s (last error: $last)."
}

function Get-NacosAccessToken([string]$Base, [string]$User, [string]$Pass, [int]$TimeoutSeconds) {
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    $last = "no attempt"
    while ((Get-Date) -lt $deadline) {
        try {
            $login = Invoke-RestMethod -Method Post -Uri "$Base/nacos/v1/auth/login" `
                -ContentType "application/x-www-form-urlencoded" `
                -Body @{ username = $User; password = $Pass } -TimeoutSec 10
            if (-not [string]::IsNullOrWhiteSpace($login.accessToken)) {
                return $login.accessToken
            }
            $last = "login response contained no accessToken"
        } catch {
            $last = $_.Exception.Message
        }
        Start-Sleep -Seconds 3
    }
    throw "Nacos login at $Base failed within ${TimeoutSeconds}s (last error: $last)."
}

Wait-NacosReady -Base $Server -TimeoutSeconds $WaitSeconds
$accessToken = Get-NacosAccessToken -Base $Server -User $Username -Pass $Password -TimeoutSeconds $WaitSeconds

$tokenParam = [uri]::EscapeDataString($accessToken)
$groupParam = [uri]::EscapeDataString($Group)
$nsParam = [uri]::EscapeDataString($Namespace)
$configUrl = "$Server/nacos/v3/admin/cs/config"

# Windows PowerShell 5.1 用哈希表当 -Body 时按系统 ANSI 编码非 ASCII 字符，
# 会把配置里的中文写成乱码（例如 "网关" -> "ç½å³"）。
# 因此这里手工做百分号编码：EscapeDataString 会把非 ASCII 按 UTF-8 编码成
# %XX%XX%XX，请求体变成纯 ASCII，杜绝编码歧义。
function New-FormBody([hashtable]$Fields) {
    $pairs = foreach ($k in $Fields.Keys) {
        "{0}={1}" -f [uri]::EscapeDataString([string]$k), [uri]::EscapeDataString([string]$Fields[$k])
    }
    # 前面的逗号不能省：PowerShell 会把函数返回的 byte[] 展开成 Object[]，
    # 那样 -Body 收到的是 "97 61 49..." 这种十进制字节串，服务端直接 403。
    return ,([System.Text.Encoding]::UTF8.GetBytes(($pairs -join '&')))
}

# 同时导入 .yaml 与 .json：
#   .yaml → 各服务的 spring 配置
#   .json → Sentinel 的网关流控规则（Sentinel 规则约定用 JSON，dashboard 导出的也是 JSON）
# 数据 id 就是文件名，所以网关侧 datasource 的 data-id 必须与文件名**完全一致** ——
# 对不上不会报错，只会表现为"规则怎么都不生效"，是这类配置最常见的排查陷阱。
#
# ⚠️ 发布时的 type 必须**按扩展名**给，不能固定写 "yaml"。
#   Nacos 用 type 决定控制台里用哪种编辑器打开、怎么高亮；把 Sentinel 的 .json 规则标成 YAML 后，
#   控制台会按 YAML 打开它。内容本身是**原样存储**的（所以 Sentinel 解析不受影响 ——
#   这也正是这个错一直没被发现的原因），但很容易在控制台里被人手工改坏，排查时也会误导。
$configFiles = Get-ChildItem -Path $PSScriptRoot |
    Where-Object { -not $_.PSIsContainer } |
    Where-Object { $_.Extension -in ".yaml", ".json" } |
    Where-Object { $_.Name -notlike "application*" } |
    Sort-Object Name

$failed = @()

foreach ($file in $configFiles) {
    $dataId = $file.Name
    $content = Get-Content -Raw -Encoding utf8 $file.FullName

    # 与上面的 $configFiles 配套：.json → json，其余 → yaml
    $configType = if ($file.Extension.ToLowerInvariant() -eq ".json") { "json" } else { "yaml" }

    $publishBody = New-FormBody @{
        dataId      = $dataId
        groupName   = $Group
        namespaceId = $Namespace
        type        = $configType
        content     = $content
        accessToken = $accessToken
    }

    try {
        $result = Invoke-RestMethod -Method Post -Uri $configUrl -ContentType "application/x-www-form-urlencoded; charset=utf-8" -Body $publishBody -TimeoutSec 30
        if ($result.code -ne 0) {
            $failed += $dataId
            Write-Warning "Failed  $dataId -> $($result.message)"
            continue
        }
    } catch {
        $failed += $dataId
        Write-Warning "Failed  $dataId -> publish error: $($_.Exception.Message)"
        continue
    }

    # 回读校验，确保 Nacos 中的内容与本地文件完全一致。
    # 这里必须显式按 UTF-8 解码响应体：PS 5.1 的 Invoke-RestMethod 会按系统 ANSI
    # 解码 JSON 响应，含中文的配置会被误判成"回读不一致"（字节数≠字符数）。
    $readUrl = "$configUrl" + "?dataId=" + [uri]::EscapeDataString($dataId) + "&groupName=$groupParam&namespaceId=$nsParam&accessToken=$tokenParam"
    try {
        $wc = New-Object System.Net.WebClient
        $wc.Encoding = [System.Text.Encoding]::UTF8
        try {
            $readBack = ($wc.DownloadString($readUrl) | ConvertFrom-Json)
        } finally {
            $wc.Dispose()
        }
    } catch {
        $failed += $dataId
        Write-Warning "Failed  $dataId -> read-back error: $($_.Exception.Message)"
        continue
    }

    $remote = $readBack.data.content
    if ($remote -ne $content) {
        $failed += $dataId
        Write-Warning "Failed  $dataId -> verify mismatch (local $($content.Length) vs remote $($remote.Length) chars)"
        continue
    }

    Write-Host "Published $dataId (type=$configType, $($content.Length) chars, verified)"
}

if ($failed.Count -gt 0) {
    throw "Nacos publish failed for: $($failed -join ', ')"
}

Write-Host "All $($configFiles.Count) configs published to $Server (namespace=$Namespace, group=$Group)."
