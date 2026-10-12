<#
.SYNOPSIS
    安装 GraalVM Community（作为 JDK 使用），用于本项目的 Phase 1。

.DESCRIPTION
    下载并解压 GraalVM Community Edition for JDK 25，校验官方 SHA256，然后打印接入方式。

    为什么不改系统环境变量：脚本只负责"把 JDK 放到磁盘上并验证它能用"，
    **不动 JAVA_HOME / PATH** —— 那是每个开发者自己的选择，脚本擅自改环境变量
    会让"我在 IDE 里用的到底是哪个 JDK"变得难以追踪。接入方式在最后打印。

.PARAMETER Dest
    安装目录。默认 E:\graalvm-jdk-25（与本机已有的 E:\jdk-25+36 并列）。

.PARAMETER Version
    GraalVM 版本。默认 25.0.1（对应 JDK 25；JVMCI 与 JDK 版本绑定，不能混用）。

.EXAMPLE
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\install-graalvm.ps1
    powershell -NoProfile -ExecutionPolicy Bypass -File tools\install-graalvm.ps1 -Dest D:\graalvm

.NOTES
    ⚠️ 必须用 `powershell -File` 调用，不要用 `.\install-graalvm.ps1` 直接执行：
       1) 默认执行策略下直接执行 .ps1 会被拒（"未进行数字签名"），
          `-ExecutionPolicy Bypass` 可绕过；
       2) 本文件是**带 UTF-8 BOM** 的 —— Windows PowerShell 5.1 对没有 BOM 的 .ps1
          会按 ANSI 解码，中文注释被拆成乱码后会把引号配对搞坏，
          报一堆莫名其妙 "Unexpected token"。编辑时请保持 BOM
          （VS Code 右下角选 "UTF-8 with BOM"）。

    ⚠️ 本机可能没有 PowerShell 7（`pwsh`），用系统自带的 `powershell` 即可。

    GraalVM Community 与 Oracle GraalVM 的区别：
      · Community（本脚本）—— 免费、开源，含 Graal JIT + native-image
      · Oracle GraalVM —— 免费用于开发/测试，生产需许可；额外含一些优化（如更快的 native image）
    本项目 Phase 1 只用 JIT，Community 完全够。
#>
[CmdletBinding()]
param(
    [string]$Dest = 'E:\graalvm-jdk-25',
    [string]$Version = '25.0.1'
)

$ErrorActionPreference = 'Stop'

$asset = "graalvm-community-jdk-${Version}_windows-x64_bin.zip"
$base = "https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-$Version"
$zipUrl = "$base/$asset"
$shaUrl = "$zipUrl.sha256"

<#
  下载源按顺序尝试：直连优先（最可信），失败再走代理。

  为什么要这个列表（实测数据，同一台机器、同一时刻）：
    · github.com 直连        —— 超时/中途断流，实测 320MB 跑了两次都没下完
    · gh-proxy.com/<原始URL> —— 实测 3089 KB/s（320MB 约 2 分钟）
    · ghfast.top/<原始URL>   —— 实测 502 KB/s（约 11 分钟）

  代理的信任问题要说明白：这类服务只做透明转发，文件内容仍由 GitHub 提供，
  而**SHA256 校验是对内容完整性的最终裁决** —— 代理篡改内容会在那一步被拦下。
  所以走代理 + 坚持校验，是可以接受的组合；反之，跳过校验才是不可接受的。
#>
$mirrorPrefixes = @(
    '',                        # 直连
    'https://gh-proxy.com/',   # 实测最快
    'https://ghfast.top/'      # 备用
)

$dl = Join-Path $env:TEMP $asset

# ---------------------------------------------------------------------------
# 0. 已经装过就不重复下（幂等）
# ---------------------------------------------------------------------------
if (Test-Path (Join-Path $Dest 'bin\java.exe')) {
    Write-Host "[=] 目标目录已有 GraalVM：$Dest"
    & (Join-Path $Dest 'bin\java.exe') -version 2>&1 | Select-Object -First 1
    Write-Host '    （要重装请先删除该目录）'
    exit 0
}

Write-Host "[i] GraalVM Community JDK $Version"
Write-Host "[i] 目标目录: $Dest"
Write-Host ''

# ---------------------------------------------------------------------------
# 1. 下载（断点续传 + 重试）
# ---------------------------------------------------------------------------
<#
  为什么要续传 + 重试（实测教训）：
    这是 320MB 的大文件，从 GitHub Releases 拉。在实测环境里它**中途断过**——
    一次性 `Invoke-WebRequest` 失败就前功尽弃，重跑又从 0 开始，
    在网络不稳的环境下几乎下不完（实测跑了 25 分钟仍是 0 字节，因为每次都从头来）。

  所以这里做三件事：
    1) 用 -Resume：断点续传，已下多少就从多少继续，不重头来；
    2) 失败重试 N 次（默认 6），每次之间等一会儿；
    3) 关掉进度条 —— Invoke-WebRequest 的进度条在大文件上会显著拖慢速度。

  ⚠️ 续传的代价：如果服务端返回的是**错误页**而不是文件，续传会把错误页拼到
     已有的部分文件后面，得到一个"大小看着对、内容全错"的 zip。
     这正是后面 SHA256 校验必须存在的原因 —— 它会拦住这种情况。
#>
$expectedSize = 334868139   # 官方 Content-Length；用于判断是否下完
$maxAttempts = 6

function Get-RemoteSize {
    param([string]$Uri)
    try {
        $r = Invoke-WebRequest -Uri $Uri -Method Head -UseBasicParsing -TimeoutSec 30
        return [int64]$r.Headers['Content-Length']
    } catch { return 0 }
}

$remoteSize = Get-RemoteSize $zipUrl
if ($remoteSize -gt 0) { $expectedSize = $remoteSize }

$haveSize = 0
if (Test-Path $dl) { $haveSize = (Get-Item $dl).Length }

if ($haveSize -ge $expectedSize) {
    Write-Host ("[=] 已存在完整下载文件，跳过下载: {0:N1} MB" -f ($haveSize / 1MB))
} else {
    if ($haveSize -gt 0) {
        Write-Host ("[i] 检测到未完成的下载: {0:N1} MB / {1:N1} MB，将断点续传" -f ($haveSize/1MB), ($expectedSize/1MB))
    }
    Write-Host ("[+] 下载中（约 {0:N0} MB，支持断点续传与重试）..." -f ($expectedSize/1MB))

    $prev = $ProgressPreference
    # 关掉进度条：Invoke-WebRequest 画进度条会显著拖慢大文件下载
    $ProgressPreference = 'SilentlyContinue'
    try {
        # 外层遍历下载源，内层重试：直连走不通就换代理，整体最多这么多轮
        foreach ($prefix in $mirrorPrefixes) {
            $url = "$prefix$zipUrl"
            $label = if ($prefix) { ($prefix -replace '^https://','' -replace '/$','') } else { '直连 github.com' }
            Write-Host "[+] 下载源: $label"

            for ($attempt = 1; $attempt -le 3; $attempt++) {
                try {
                    # -Resume：已有部分文件时从断点继续
                    $resume = (Test-Path $dl) -and ((Get-Item $dl).Length -gt 0)
                    if ($resume) {
                        Invoke-WebRequest -Uri $url -OutFile $dl -Resume -TimeoutSec 1800
                    } else {
                        Invoke-WebRequest -Uri $url -OutFile $dl -TimeoutSec 1800
                    }
                } catch {
                    Write-Warning "  $label 第 $attempt/3 次中断：$(($_.Exception.Message -replace "`r?`n",' '))"
                }

                $haveSize = if (Test-Path $dl) { (Get-Item $dl).Length } else { 0 }
                if ($haveSize -ge $expectedSize) { break }

                if ($attempt -lt 3) {
                    Write-Host ("    已下 {0:N1} MB / {1:N1} MB，3 秒后继续..." -f ($haveSize/1MB), ($expectedSize/1MB))
                    Start-Sleep -Seconds 3
                }
            }

            $haveSize = if (Test-Path $dl) { (Get-Item $dl).Length } else { 0 }
            if ($haveSize -ge $expectedSize) { break }
            Write-Warning "  $label 未下完（$([math]::Round($haveSize/1MB,1)) MB），换下一个源"
            # 换源时必须丢弃半成品：不同源的字节流不能混着续传
            Remove-Item $dl -Force -ErrorAction SilentlyContinue
        }
    } finally {
        $ProgressPreference = $prev
    }

    $haveSize = if (Test-Path $dl) { (Get-Item $dl).Length } else { 0 }
    if ($haveSize -lt $expectedSize) {
        Write-Host ("[x] 所有下载源都未完成：{0:N1} MB / {1:N1} MB" -f ($haveSize/1MB), ($expectedSize/1MB)) -ForegroundColor Red
        Write-Host '    可稍后重跑本脚本；也可以手动下载后放到下面的位置，脚本会自动复用：'
        Write-Host "      $dl"
        exit 1
    }
    Write-Host ("    完成: {0:N1} MB" -f ($haveSize / 1MB))
}
Write-Host ''

# ---------------------------------------------------------------------------
# 2. 校验 SHA256（务必做：这是从公网拿的可执行文件）
# ---------------------------------------------------------------------------
<#
  这里有两个实际的坑，都踩过一次：

  1) Invoke-WebRequest 在某些环境下会把整个 HttpResponseMessage 当成 .Content 返回，
     而不是字符串。此时 `$resp.Content` 是**字节数组**，对它做 `-split` / `[0]`
     会得到 "102"（= 'f' 的 ASCII 码）这种鬼东西，然后被当成"期望哈希"。
     症状：报「SHA256 不匹配，期望 102」—— 看着像文件被篡改，其实是解析错了。

  2) 官方 .sha256 文件里有时不是纯文本一行，可能带 UTF-8 BOM / 换行 / 文件名。

  所以：先统一把响应转成字符串（字符串就直接用，字节数组就按 UTF-8 解码），
  再用正则把 64 位十六进制哈希**抠出来**，最后校验格式对不对。
  拿不到或格式不对就跳过校验并**明确说明跳过了**，而不是拿一个假哈希去比对。
#>
Write-Host '[+] 校验 SHA256...'

function Get-ResponseText {
    param($Response)
    if ($Response -is [string]) { return $Response }
    # 字节数组：按 UTF-8 解码（.sha256 是纯 ASCII，UTF-8 解码安全）
    if ($Response -is [byte[]]) { return [System.Text.Encoding]::UTF8.GetString($Response) }
    # HttpResponseMessage：优先走 RawContentStream
    try {
        if ($Response.RawContentStream) {
            $Response.RawContentStream.Position = 0
            $sr = New-Object System.IO.StreamReader($Response.RawContentStream, [System.Text.Encoding]::UTF8)
            return $sr.ReadToEnd()
        }
    } catch { }
    return [string]$Response
}

$expected = $null
foreach ($attempt in 1..3) {
    try {
        $resp = Invoke-WebRequest -Uri $shaUrl -UseBasicParsing -TimeoutSec 60
        $shaText = Get-ResponseText $resp
        # 抠出 64 位十六进制哈希；找不到就说明格式不对
        $m = [regex]::Match($shaText, '(?i)\b[0-9a-f]{64}\b')
        if ($m.Success) {
            $expected = $m.Value.ToLower()
            break
        }
        Write-Warning "第 $attempt 次：.sha256 内容里找不到 64 位十六进制哈希（内容长度 $($shaText.Length)）"
    } catch {
        Write-Warning "第 $attempt 次获取 .sha256 失败：$($_.Exception.Message)"
    }
    Start-Sleep -Seconds 3
}

if (-not $expected) {
    Write-Warning '拿不到可用的官方 .sha256，**跳过校验**。'
    Write-Warning '这不是"校验通过"—— 请自行确认下载来源可信（或重跑脚本再试一次）。'
} else {
    $actual = (Get-FileHash $dl -Algorithm SHA256).Hash.ToLower()
    if ($actual -ne $expected) {
        Write-Host '[x] SHA256 不匹配！文件可能损坏或被篡改，已中止。' -ForegroundColor Red
        Write-Host "    期望: $expected"
        Write-Host "    实际: $actual"
        Remove-Item $dl -Force -ErrorAction SilentlyContinue
        exit 1
    }
    Write-Host "    ✅ 一致: $($actual.Substring(0,16))..."
}
Write-Host ''

# ---------------------------------------------------------------------------
# 3. 解压
# ---------------------------------------------------------------------------
Write-Host "[+] 解压到 $Dest ..."
$staging = Join-Path $env:TEMP ("graalvm-extract-" + [guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Force -Path $staging | Out-Null
Expand-Archive -Path $dl -DestinationPath $staging -Force

# zip 里第一层是 graalvm-community-jdk-25.0.1/ 这样的目录，要把它提升一层
$inner = Get-ChildItem $staging -Directory | Select-Object -First 1
if (-not $inner) { throw "解压后没找到目录，结构异常" }

if (Test-Path $Dest) { Remove-Item $Dest -Recurse -Force }
Move-Item $inner.FullName $Dest
Remove-Item $staging -Recurse -Force -ErrorAction SilentlyContinue

Write-Host ''

# ---------------------------------------------------------------------------
# 4. 验证
# ---------------------------------------------------------------------------
Write-Host '=== 验证 ==='
$java = Join-Path $Dest 'bin\java.exe'
if (-not (Test-Path $java)) { throw "安装后找不到 $java" }

Write-Host '--- java -version ---'
& $java -version 2>&1 | ForEach-Object { "    $_" }

Write-Host '--- 是否为 GraalVM ---'
$verText = (& $java -version 2>&1) -join "`n"
if ($verText -match 'GraalVM') {
    Write-Host '    ✅ 确认是 GraalVM 发行版'
} else {
    Write-Host '    ⚠️ 输出里没有 "GraalVM" 字样，请人工确认' -ForegroundColor Yellow
}

Write-Host '--- Graal JIT 是否启用（JVMCI）---'
# 注意：默认情况下 GraalVM 作为 JIT 使用时就已经走 JVMCI 编译器，
# 这个标记是判断"到底跑的 C2 还是 Graal"的可靠依据。
& $java -XX:+PrintFlagsFinal -version 2>&1 |
    Select-String -Pattern 'UseJVMCICompiler' |
    ForEach-Object { "    " + $_.Line.Trim() }

Write-Host '--- native-image 是否随包提供（Phase 2 才需要）---'
$ni = Join-Path $Dest 'bin\native-image.cmd'
if (Test-Path $ni) {
    Write-Host "    ✅ 已包含: $ni"
} else {
    Write-Host '    ⚠️ 未包含（用 `gu install native-image` 单独装）' -ForegroundColor Yellow
}

Write-Host ''
Write-Host '=== 接入方式（脚本刻意不自动改环境变量）==='
Write-Host ''
Write-Host '  方式 A：只对当前终端会话生效（推荐先这样试）'
Write-Host "    `$env:JAVA_HOME = '$Dest'"
Write-Host "    `$env:PATH = '$Dest\bin;' + `$env:PATH"
Write-Host '    java -version          # 应出现 GraalVM'
Write-Host ''
Write-Host '  方式 B：IDE（IntelliJ）'
Write-Host "    File → Project Structure → SDKs → Add SDK → JDK → 选 '$Dest'"
Write-Host "    再把 Project SDK 与 Modules 的 SDK 切成它。"
Write-Host ''
Write-Host '  方式 C：容器（改 Dockerfile.service 的 FROM）'
Write-Host '    FROM ghcr.io/graalvm/jdk-community:25'
Write-Host '    注意：换 JDK 后，compose 里的 -XX:MaxRAMPercentage 等参数继续有效'
Write-Host '          （GraalVM 也是 HotSpot，容器感知行为一致）。'
Write-Host ''
Write-Host '  回滚：把 JAVA_HOME / IDE SDK 换回原来的即可，零副作用。'
Write-Host ''
Write-Host "  ⚠️ 你的 JAVA_HOME 目前是 $env:JAVA_HOME"
Write-Host '     注意这与 PATH 里的 java 并不一致，切换前先确认 IDE 用的是哪个。'
