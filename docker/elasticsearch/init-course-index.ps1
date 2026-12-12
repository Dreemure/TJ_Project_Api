# =============================================================================
#  创建/校验 Elasticsearch 索引 course 的 mapping（tj-search 的读法决定字段类型）
#
#  为什么必须显式建索引，不能让它被动态创建：
#    1) publishTime / updateTime 在 MySQL 里是 datetime，canal-adapter 传过来是
#       "2023-03-21 20:06:59" 这种非 ISO 字符串。ES 的日期动态探测只认
#       strict_date_optional_time / yyyy/MM/dd HH:mm:ss，识别不了这种格式，
#       会把字段动态映射成 text；而 tj-search 要按 publishTime 排序
#       （SearchServiceImpl#queryTopNByCategoryIdLv2sAndFree）和按 updateTime 做 range，
#       对 text 字段排序会直接报 "Fielddata is disabled on text fields"。
#    2) name 若被动态映射成 text(standard)，中文只会被切成单字，
#       match_phrase + highlight 的分词/高亮效果不达预期；这里显式用 IK。
#    3) sold 若索引里完全不存在，按 sold 排序会报
#       "No mapping found for [sold] in order to sort on"
#       （RecommendController 的精品好课/免费好课都按 sold 排）。
#    4) teacher 是"老师 id"，tj-search 两处都按数值使用
#       （Course.teacher: Long；SearchServiceImpl 里 Long.valueOf(vo.getTeacher())），
#       所以必须是数值类型而不是 text。
#
#  用法（宿主机）：
#    pwsh -File docker/elasticsearch/init-course-index.ps1
#  用法（Kubernetes 的 tj-es-init Job）：
#    pwsh -File /elasticsearch/init-course-index.ps1 -EsUri http://tj-elasticsearch:9200
#
#  参数：
#    -Recreate   索引已存在时先删除再重建（会丢数据，仅在需要修正错误 mapping 时使用）
# =============================================================================
[CmdletBinding()]
param(
    [string]$EsUri = "http://127.0.0.1:9200",
    [string]$IndexName = "course",
    [switch]$Recreate,
    [int]$WaitSeconds = 180,
    [string]$ElasticPassword = $env:ELASTIC_PASSWORD
)

$ErrorActionPreference = "Stop"
$EsUri = $EsUri.TrimEnd("/")

# xpack 开启后所有请求都要带 Basic 认证；密码从环境变量取，避免写进脚本
$headers = @{}
if ($ElasticPassword) {
    $headers["Authorization"] = "Basic " + [Convert]::ToBase64String(
        [Text.Encoding]::UTF8.GetBytes("elastic:$ElasticPassword"))
}

# ---------------------------------------------------------------- 1. 等 ES 就绪
Write-Host "==> 等待 Elasticsearch 就绪：$EsUri"
$deadline = (Get-Date).AddSeconds($WaitSeconds)
$health = $null
while ((Get-Date) -lt $deadline) {
    try {
        $health = Invoke-RestMethod -Uri "$EsUri/_cluster/health" -TimeoutSec 5 -Headers $headers
        break
    } catch {
        Start-Sleep -Seconds 3
    }
}
if ($null -eq $health) {
    Write-Error "Elasticsearch 在 $WaitSeconds 秒内没有就绪：$EsUri"
    exit 1
}
Write-Host ("    cluster={0} status={1} nodes={2}" -f $health.cluster_name, $health.status, $health.number_of_nodes)

# --------------------------------------------- 2. 索引是否已存在 / 是否需要重建
$exists = $false
try {
    Invoke-RestMethod -Uri "$EsUri/$IndexName" -Method Head -TimeoutSec 5 -Headers $headers | Out-Null
    $exists = $true
} catch {
    $exists = $false
}

if ($exists -and $Recreate) {
    Write-Host "==> 索引 $IndexName 已存在，-Recreate 指定：删除后重建"
    Invoke-RestMethod -Uri "$EsUri/$IndexName" -Method Delete -TimeoutSec 30 -Headers $headers | Out-Null
    $exists = $false
}

# ------------------------------------------------------------------ 3. 建索引
# 字段类型的依据（逐条对应 tj-search 的读法）：
#   id              long     —— Course.id: Long，_id 也是它的字符串形式
#   name            text+ik  —— 唯一被 match_phrase 检索并 highlight 的字段
#                              （CourseRepository.DEFAULT_QUERY_NAME = "name"）
#   categoryIdLv1-3 long     —— term / terms 过滤（CATEGORY_ID_LV1..3）
#   free            boolean  —— term 过滤（FREE），MySQL 里是 tinyint 0/1
#   type            integer  —— term 过滤（TYPE），来自 course_type tinyint
#   sold            integer  —— sort（SOLD），painless 自增 ctx._source.sold
#   price           long     —— CourseVO.price: Long；MySQL 是 int UNSIGNED（上限 4294967295 超出 int32）
#   score           integer  —— CourseVO 会返回，_source excludes 里有它
#   teacher         long     —— 老师 id，按数值使用（见文件头第 4 点）
#   sections        integer  —— 章节数，来自 section_num
#   coverUrl        keyword  —— 只展示不检索（index=false）
#   status          integer  —— CourseRepository.STATUS / CourseStatus 枚举
#   publishTime     date     —— sort 用；格式必须兼容 "yyyy-MM-dd HH:mm:ss"
#   updateTime      date     —— range 过滤用，格式同上
#   createTime      date     —— 备用
$mappingJson = @'
{
  "settings": {
    "number_of_shards": 1,
    "number_of_replicas": 0
  },
  "mappings": {
    "properties": {
      "id":            { "type": "long" },
      "name":          { "type": "text", "analyzer": "ik_max_word", "search_analyzer": "ik_smart" },
      "categoryIdLv1": { "type": "long" },
      "categoryIdLv2": { "type": "long" },
      "categoryIdLv3": { "type": "long" },
      "free":          { "type": "boolean" },
      "type":          { "type": "integer" },
      "sold":          { "type": "integer" },
      "price":         { "type": "long" },
      "score":         { "type": "integer" },
      "teacher":       { "type": "long" },
      "sections":      { "type": "integer" },
      "coverUrl":      { "type": "keyword", "index": false },
      "status":        { "type": "integer" },
      "publishTime":   { "type": "date", "format": "yyyy-MM-dd HH:mm:ss||yyyy-MM-dd'T'HH:mm:ss||strict_date_optional_time||epoch_millis" },
      "updateTime":    { "type": "date", "format": "yyyy-MM-dd HH:mm:ss||yyyy-MM-dd'T'HH:mm:ss||strict_date_optional_time||epoch_millis" },
      "createTime":    { "type": "date", "format": "yyyy-MM-dd HH:mm:ss||yyyy-MM-dd'T'HH:mm:ss||strict_date_optional_time||epoch_millis" }
    }
  }
}
'@

if (-not $exists) {
    Write-Host "==> 创建索引 $IndexName（显式 mapping）"
    $bytes = [System.Text.Encoding]::UTF8.GetBytes($mappingJson)
    $resp = Invoke-RestMethod -Uri "$EsUri/$IndexName" -Method Put `
        -ContentType "application/json; charset=utf-8" -Body $bytes -TimeoutSec 60 -Headers $headers
    Write-Host ("    acknowledged={0} shards_acknowledged={1} index={2}" -f $resp.acknowledged, $resp.shards_acknowledged, $resp.index)
} else {
    Write-Host "==> 索引 $IndexName 已存在，跳过创建（如需重建请加 -Recreate）"
}

# --------------------------------------------------- 4. 回读并打印关键 mapping
Write-Host "==> 当前 $IndexName mapping："
$m = (Invoke-RestMethod -Uri "$EsUri/$IndexName/_mapping" -TimeoutSec 15 -Headers $headers).$IndexName.mappings.properties
$expect = @{
    "id" = "long"; "name" = "text"; "categoryIdLv1" = "long"; "categoryIdLv2" = "long";
    "categoryIdLv3" = "long"; "free" = "boolean"; "type" = "integer"; "sold" = "integer";
    "price" = "long"; "score" = "integer"; "teacher" = "long"; "sections" = "integer";
    "coverUrl" = "keyword"; "status" = "integer"; "publishTime" = "date";
    "updateTime" = "date"; "createTime" = "date"
}
$bad = @()
foreach ($f in $expect.Keys | Sort-Object) {
    $actual = $m.$f.type
    $flag = if ($actual -eq $expect[$f]) { "OK  " } else { $bad += $f; "FAIL" }
    Write-Host ("    [{0}] {1,-15} 期望={2,-8} 实际={3}" -f $flag, $f, $expect[$f], $actual)
}
if ($m.name.analyzer) { Write-Host ("    name.analyzer={0} search_analyzer={1}" -f $m.name.analyzer, $m.name.search_analyzer) }
if ($m.publishTime.format) { Write-Host ("    publishTime.format={0}" -f $m.publishTime.format) }

if ($bad.Count -gt 0) {
    Write-Error ("以下字段类型与预期不符：{0}" -f ($bad -join ", "))
    exit 1
}
Write-Host "==> 索引 $IndexName 就绪且 mapping 校验通过"
exit 0
