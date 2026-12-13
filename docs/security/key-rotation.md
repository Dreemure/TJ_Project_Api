# JWT 密钥轮换演练与自动化

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：auth-service RS256 签名密钥对（Secret `gateway-signing-key`）的手工轮换演练、回滚与双钥窗口管理。

> 对象：auth-service 的 RS256 签名密钥对，即 Secret `gateway-signing-key` 里的 `private_key.pem` / `public_key.pem`。
> 自动化：[scripts/rotate-jwt-keys.ps1](../../scripts/rotate-jwt-keys.ps1)。本文只描述手工演练；脚本不会访问集群，也不会改 Secret。
> 相关文档：[认证](authentication.md) · [密码学算法](crypto-algorithms.md) · [Kubernetes 部署](../deployment/kubernetes.md) · [Spring Security 实现](spring-security-impl.md)。

## 0. 先看结论

轮换不是“换一把钥匙再重启”这么简单：旧 access token 最长还能活 30 分钟，旧 refresh token 最长 7 天。正确做法是 **新钥匙签发 + 旧公钥留在 `previous-public-key-path` 过渡 + 网关刷新 JWKS**，等旧 refresh token 自然过期后再删旧公钥。

一次完整演练的顺序：

1. 备份当前 Secret 和本地私钥；
2. `scripts/rotate-jwt-keys.ps1 -Force` 生成新钥匙，旧公钥保存为 `jwt-public-old.pem`；
3. 把新私钥、新公钥、旧公钥三份都写进 `gateway-signing-key`；
4. 给 auth 增加 `previous-public-key-path` 指向旧公钥，滚动重启；
5. 验证 `/v2/jwks` 返回两把 key、旧 token 仍可用；
6. 至少等 `refresh-ttl`（默认 7 天）后删旧公钥、移除 previous 配置、再重启一次；
7. 确认 JWKS 只剩一把 key，删除本地临时文件和备份。

## 1. 密钥当前放在哪

k8s（kind 及现有清单）的真实结构：

```text
Secret gateway-signing-key
├── private_key.pem          PKCS#8 私钥，签发新 token
├── public_key.pem           X.509 公钥，/v2/jwks 暴露、验签
└── previous_public_key.pem  过渡期旧公钥（轮换时才有这个 key）
```

挂载与配置：

| 位置 | 内容 |
| --- | --- |
| `k8s/apps/backend-services.yaml` | 把 `gateway-signing-key` 挂到 `/run/secrets/gateway-private-key`，`defaultMode: 0440` |
| auth 的 Deployment env | `TJ_JWT_PRIVATE_KEY=file:/run/secrets/gateway-private-key/private_key.pem`、`TJ_JWT_PUBLIC_KEY=file:/run/secrets/gateway-private-key/public_key.pem` |
| 过渡期新增 env | `TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH=file:/run/secrets/gateway-private-key/previous_public_key.pem` |
| Nacos `auth-service.yaml` / `application.yaml` | `tj.auth.jwt.previous-public-key-path`，注释里留了 `${TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY:}` 占位 |

两个容易踩错的点：

- **`tj-security-secret` 不存放 JWT 密钥**，它只有字段加密/盲索引密钥（`TJ_FIELD_*`）。如果你的部署确实把 JWT 密钥放在别的 Secret，或放在 `JWT_PRIVATE_KEY` / `JWT_PUBLIC_KEY` 这种 base64 环境变量里，把下文命令中的 Secret 名和键名换掉即可，双钥窗口的逻辑不变。
- auth 的密钥路径只有 `file:` / `classpath:` / 裸路径三种加载方式，没有“直接读 base64 环境变量”的分支；所以即使密钥来自环境变量，最终也要落成文件，或用 initContainer/entrypoint 解码后写文件。

部署脚本实际读取的是 `docker/keys/gateway-jwt-private.pem` / `gateway-jwt-public.pem`（`k8s/generate-security-secrets.ps1` 和 `docker/scripts/generate-local-security.ps1` 都以这两个文件为准）；本脚本默认写的 `jwt-private.pem` / `jwt-public.pem` 是轮换工作副本，生成后要同步覆盖 `gateway-jwt-*`，否则下次重跑部署脚本会把 Secret 退回旧钥。

## 2. 双密钥窗口怎么配

窗口内同时存在两把公钥：**当前公钥**（新钥匙）和 **上一把公钥**（旧钥匙）。auth 用新私钥签发，同时接受两把公钥验签；网关通过 JWKS 拿到两把公钥。

| 组件 | 当前公钥 | 上一把公钥 | 说明 |
| --- | --- | --- | --- |
| auth | `public-key-path` → 新公钥 | `previous-public-key-path` → 旧公钥 | `/v2/jwks` 返回两把（新的在前）；旧 refresh token 仍可验签并换发新 token |
| gateway | 不配置时自动拉 auth 的 `/v2/jwks` | 同左 | JWKS 缓存默认 10 分钟；验签失败会立即主动刷新一次，新 token 不必等满 10 分钟 |
| gateway（静态本地公钥） | `tj.auth.jwt.public-key-path` | `tj.auth.jwt.previous-public-key-path` | 只有配置了本地公钥才需要手动配两把；走 JWKS 时不用改 |
| 业务服务 | 不解析 JWT | — | 业务服务直接信任网关注入的用户头，不持有 JWT 公钥，因此无需配置 previous；只有网关需要双钥 |
| `mp-gateway-signing-key` | 小程序 BFF 委托密钥 | — | 与 auth 的 JWT 密钥完全独立，轮换 auth 不影响它 |

auth 在两把公钥都加载后，启动日志会打印两把公钥的指纹前 16 位，便于确认加载的是哪一对：

```text
已加载上一把 JWT 公钥（轮换过渡），指纹：xxxxxxxxxxxxxxxx
JWT 签发器初始化完成，算法：RS256，公钥指纹：yyyyyyyyyyyyyyyy
```

### 2.1 两种配置写法别混

repo 里有两种名字，含义相同、来源不同：

- **直接环境变量**：`TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH`。Spring Boot 的 relaxed binding 会映射到 `tj.auth.jwt.previous-public-key-path`，不需要改 Nacos，适合 k8s 演练。
- **Nacos/YAML 占位符**：`previous-public-key-path: ${TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY:}`。只有在 Nacos 里取消注释后，这个环境变量才生效；本地 `docker compose` 常用这一种。

本次演练使用第一种（`..._PATH`），改动面最小。若你维护的 Nacos 配置已经取消了占位符注释，就设置 `TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY`，不要再同时设置 `..._PATH`，避免两个来源打架。

## 3. kind 演练步骤

以下命令默认在仓库根目录、`kubectl` 指向 kind 集群（`kubectl config current-context` 应为 `kind-*` 或 `docker-desktop`），命名空间 `tj`。**不要在生产集群照抄**，生产要先走变更评审。

### 3.1 备份（必须先做）

脚本会覆盖 `docker/keys/jwt-private.pem`，不会保留旧私钥；回滚所需的旧私钥只能靠这一步留底。

```powershell
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$backup = "backup\jwt-rotation-$stamp"
New-Item -ItemType Directory -Force $backup | Out-Null

Copy-Item docker\keys\jwt-private.pem "$backup\jwt-private.pre.pem"
Copy-Item docker\keys\jwt-public.pem  "$backup\jwt-public.pre.pem"
if (Test-Path docker\keys\gateway-jwt-private.pem) {
    Copy-Item docker\keys\gateway-jwt-private.pem "$backup\gateway-jwt-private.pre.pem"
    Copy-Item docker\keys\gateway-jwt-public.pem  "$backup\gateway-jwt-public.pre.pem"
}
# 下面两份 YAML 只作审计/对比，回滚不使用它们（见第 4 节）
kubectl -n tj get secret gateway-signing-key -o yaml | Set-Content -Encoding utf8 "$backup\gateway-signing-key.yaml"
kubectl -n tj get deployment auth-service -o yaml | Set-Content -Encoding utf8 "$backup\auth-service.yaml"

Write-Host "备份目录：$backup"
```

备份目录里有私钥，演练结束后删除，不要提交到 git（`backup/` 不在仓库忽略列表时尤其注意）。

### 3.2 生成新钥匙

先用 `-DryRun` 看一眼计划；目标文件已存在时脚本默认拒绝覆盖，确认后才加 `-Force`。

```powershell
.\scripts\rotate-jwt-keys.ps1 -OutDir .\docker\keys -DryRun
.\scripts\rotate-jwt-keys.ps1 -OutDir .\docker\keys -Force
```

脚本兼容 PowerShell 7 与 Windows PowerShell 5.1。被执行策略拦住时，用 `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\rotate-jwt-keys.ps1 ...`。

生成后同步到部署脚本实际读取的 `gateway-jwt-*`（这两个文件 §3.1 已备份）：

```powershell
Copy-Item docker\keys\jwt-private.pem docker\keys\gateway-jwt-private.pem -Force
Copy-Item docker\keys\jwt-public.pem  docker\keys\gateway-jwt-public.pem -Force
```

输出里会给出三个文件的 sha256 前 16 位。`-Force` 的行为：

- 当前 `jwt-public.pem` 先复制为 `jwt-public-old.pem`；
- 如果 `jwt-public-old.pem` 已存在（第二次轮换），先归档为 `jwt-public-old.<yyyyMMdd-HHmmss>.pem`，不覆盖历史；
- 然后生成 RSA-2048 新对，写 `jwt-private.pem` / `jwt-public.pem`。

脚本会自检公私钥是否配对、PEM 头尾和 DER 是否完整；PEM 校验在临时文件上完成，通过后才替换 `jwt-*.pem`，因此编码/自检失败不会覆盖现有的钥匙对（2026-12-13 演练按此验证，见 §8）。

### 3.3 把三把钥匙写进 Secret

```powershell
kubectl -n tj create secret generic gateway-signing-key `
  --from-file=private_key.pem=docker/keys/jwt-private.pem `
  --from-file=public_key.pem=docker/keys/jwt-public.pem `
  --from-file=previous_public_key.pem=docker/keys/jwt-public-old.pem `
  --dry-run=client -o yaml | kubectl apply -f -
```

检查三个 key 都在（输出里应同时看到 `private_key.pem`、`public_key.pem`、`previous_public_key.pem`）：

```powershell
kubectl -n tj get secret gateway-signing-key -o jsonpath='{.data}'
```

`--dry-run=client` 只生成 YAML，`| kubectl apply -f -` 才真正写集群。`kubectl apply` 对 Secret 的 `data` 是合并语义，所以这里能把 `previous_public_key.pem` 加进去；反过来说，**它不会自动删掉旧 key**，窗口结束时要显式 patch 删除（见 §5）。

### 3.4 给 auth 加 previous 配置并滚动重启

```powershell
kubectl -n tj set env deployment/auth-service `
  TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH=file:/run/secrets/gateway-private-key/previous_public_key.pem

kubectl -n tj rollout status deployment/auth-service --timeout=180s
```

`kubectl set env` 会改 Pod 模板并自动触发一次滚动更新，不需要再手动 `rollout restart`。如果这个 env 之前已经存在、这次只是换了钥匙，才需要：

```powershell
kubectl -n tj rollout restart deployment/auth-service
```

顺序不能反：**先更新 Secret，再触发滚动**。否则新 Pod 在旧 Secret 上启动，`previous_public_key.pem` 不存在，auth 会直接启动失败（这是有意的 fail-fast）。

### 3.5 验证

#### 3.5.1 JWKS 返回两把 key

```powershell
kubectl -n tj port-forward svc/auth-service 10011:10011
```

另开一个终端：

```powershell
curl.exe -s http://127.0.0.1:10011/v2/jwks
```

`/v2/jwks` 的响应是一把或两把 key。用 PowerShell 解析更直观：

```powershell
$jwks = Invoke-RestMethod http://127.0.0.1:10011/v2/jwks
$jwks.keys | Select-Object kid, kty, alg | Format-Table -AutoSize
```

预期：

- `keys` 数量为 **2**（窗口结束后应回到 1）；
- 一把是轮换前的旧 `kid`，一把是新 `kid`；
- `kid` 是公钥 DER 的 SHA-256 前 16 字节再做 Base64URL（无 padding，通常 22 个字符），同一把钥匙稳定不变；派生规则集中在 [crypto-algorithms.md](crypto-algorithms.md) §4，这里只用于核对新旧钥。

也可以从 auth 日志确认两把都加载了：

```powershell
kubectl -n tj logs deployment/auth-service --tail=100 |
  Select-String '上一把 JWT 公钥|JWT 签发器'
```

#### 3.5.2 旧 token 仍然可用

**浏览器端（推荐，端到端）**：轮换前打开管理端并保持登录，轮换完成后不要重新登录，直接点一个会请求后端的操作。window 内旧 access token 应继续被接受；等 access token 过期（默认 30 分钟）后，前端用旧 refresh token 换新 token，也应成功，换回来的新 token 头部 `kid` 已经是新 kid。

**离线验签（不用网关、不受 DPoP 影响）**：把轮换前拿到的 access token 存下来，用下面的 Node 脚本验证它的 `kid` 仍在 JWKS 里、签名仍能通过：

```javascript
// old-token-check.mjs  node old-token-check.mjs <access-token>
const [h, p, s] = process.argv[2].split('.');
const header = JSON.parse(Buffer.from(h, 'base64url'));
const jwks = await (await fetch('http://127.0.0.1:10011/v2/jwks')).json();
const jwk = jwks.keys.find((k) => k.kid === header.kid);
if (!jwk) {
  console.error(`old kid ${header.kid} missing; keys=${jwks.keys.map((k) => k.kid).join(',')}`);
  process.exit(1);
}
const key = await crypto.subtle.importKey(
  'jwk', jwk,
  { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
  false, ['verify'],
);
const valid = await crypto.subtle.verify(
  'RSASSA-PKCS1-v1_5', key,
  Buffer.from(s, 'base64url'),
  Buffer.from(`${h}.${p}`),
);
console.log(`kid=${header.kid} keys=${jwks.keys.length} signatureValid=${valid}`);
if (!valid) process.exit(1);
```

> 为什么不用 `curl -H "Authorization: Bearer <旧 token>"` 直接打网关？网关的 `DpopFilter` 要求 access token 附带 DPoP proof（校验 `htm`/`htu`/`ath`/`cnf.jkt`），裸 curl 没有 proof，会先被 401 拦下，这不是轮换失败。要么用已登录的前端，要么用上面的离线验签。

#### 3.5.3 网关切到新 key

新登录拿到的 token `kid` 应等于 `/v2/jwks` 里新 key 的 `kid`；网关验签失败时会主动刷新一次 JWKS，正常不需要重启网关。若网关配的是静态本地公钥（`tj.auth.jwt.public-key-path`），则要同时给它配 `previous-public-key-path`，或改回 JWKS 模式。

## 4. 回滚

出现以下情况时回滚：auth 启动失败、JWKS 只有一把且不是预期、网关大面积 401、新 token 无法验签。

```powershell
# 0) 新开终端时先指到 §3.1 的备份目录
$backup = "backup\jwt-rotation-<你的时间戳>"

# 1) 恢复旧私钥/公钥（用 §3.1 的备份）
kubectl -n tj create secret generic gateway-signing-key `
  --from-file=private_key.pem="$backup\jwt-private.pre.pem" `
  --from-file=public_key.pem="$backup\jwt-public.pre.pem" `
  --dry-run=client -o yaml | kubectl apply -f -

# 2) 移除 previous key（apply 不会自动删 map key；若本来就没有这个 key 会报错，可先查再执行）
kubectl -n tj patch secret gateway-signing-key --type=json `
  -p='[{"op":"remove","path":"/data/previous_public_key.pem"}]'

# 3) 去掉 previous 环境变量，重启 auth
kubectl -n tj set env deployment/auth-service TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH-
kubectl -n tj rollout restart deployment/auth-service
kubectl -n tj rollout status deployment/auth-service --timeout=180s

# 4) 本地 gateway-jwt-* 也回退，避免下次部署脚本用新钥匙重建 Secret
Copy-Item "$backup\gateway-jwt-private.pre.pem" docker\keys\gateway-jwt-private.pem -Force
Copy-Item "$backup\gateway-jwt-public.pre.pem"  docker\keys\gateway-jwt-public.pem -Force
```

回滚后的影响：

- 旧私钥重新生效，轮换前签发的 token 继续可用；
- 轮换后新私钥签发的 token 失去验签来源，网关刷新 JWKS 后这些会话需要重新登录；
- 网关最多 10 分钟才会刷新回一把 key 的 JWKS，期间新 token 可能仍按缓存验签通过，不要把它当成“回滚即吊销”。

如果只改了 Deployment env、Secret 未动，可以直接 `kubectl rollout undo deployment/auth-service` 回到上一版；但 Secret 已经换成新钥匙时，单靠 `rollout undo` 不够，必须同时恢复 Secret。

## 5. 窗口结束：什么时候删旧公钥

| token | 默认有效期 | 旧钥删除后的影响 |
| --- | --- | --- |
| access token | 30m | 最多 30 分钟内自然过期；网关缓存刷新后旧 token 不再通过 |
| refresh token | 7d | 删除后立即无法用旧 refresh 换新 token，用户需要重新登录 |
| remember-me | 7d | 同上 |

**推荐窗口：至少 7 天（`refresh-ttl`）**。这样旧 refresh token 全部自然过期，活跃用户在窗口内已经换到新 key，删旧钥不会造成强制掉线。

如果演练可以接受强制重新登录，30 分钟后删也可以（旧 access token 已过期）；生产环境不建议为了“快”牺牲用户体验。

窗口结束的清理命令：

```powershell
# 1) 从 Secret 删除旧公钥（kubectl apply 两 key 清单不会删掉第三把，必须显式 remove）
kubectl -n tj patch secret gateway-signing-key --type=json `
  -p='[{"op":"remove","path":"/data/previous_public_key.pem"}]'

# 2) 去掉 previous 配置并重启
kubectl -n tj set env deployment/auth-service TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH-
kubectl -n tj rollout restart deployment/auth-service
kubectl -n tj rollout status deployment/auth-service --timeout=180s

# 3) 确认 JWKS 只剩一把
curl.exe -s http://127.0.0.1:10011/v2/jwks
```

删除时机的小结：

- 不要在轮换当天删旧 key，否则仍持有旧 refresh token 的会话（最长 7 天）会被强制重新登录；
- 删除后 `/v2/jwks` 必须只剩一把，auth 日志不再出现“已加载上一把 JWT 公钥”；
- 旧 access token 在网关侧可能因 JWKS 缓存多活最多 10 分钟，不要把它当成“删钥即吊销”；
- 确认无误后再删本地 `docker/keys/jwt-public-old.pem`、`jwt-public-old.<时间戳>.pem` 和 §3.1 的备份目录；备份里有私钥，删除前确认不再需要回滚。

## 6. 排障

| 现象 | 优先检查 | 处理 |
| --- | --- | --- |
| auth Pod `CrashLoopBackOff`，日志提示密钥文件不存在 | Secret 里有没有 `previous_public_key.pem`；env 路径拼写；挂载目录 | 先补 Secret key，再滚动；auth 对缺文件是 fail-fast |
| JWKS 只有 1 把 key | env 是否真的注入；Nacos 占位符是否仍注释；Pod 是否已重启 | `kubectl -n tj exec deploy/auth-service -- env | Select-String PREVIOUS`；确认 rollout 完成 |
| 新 token 在网关 401 | 网关 JWKS 缓存未刷新；网关静态公钥没配 previous | 等 ≤10 分钟；看网关日志；临时重启网关可加速 |
| 旧 token 在窗口内 401 | 旧 access token 已过期（>30m）；旧 refresh 已过期；裸 curl 缺 DPoP proof | 用浏览器验证；确认不是 DPoP 的 401 |
| auth 启动报“公钥与私钥不匹配” | Secret 里私钥和公钥不是一对；三份文件混用 | 用 `rotate-jwt-keys.ps1` 重新生成一对，或从备份恢复整套 |
| `kubectl set env` 后没有滚动 | Deployment 没有实际变化 | `kubectl rollout restart deployment/auth-service` |
| 多副本只更新了一部分 | 滚动未完成 | `kubectl rollout status`；确认所有 Pod Ready 且 image 一致 |

## 7. 自动化边界

`scripts/rotate-jwt-keys.ps1` 只做三件事：生成 PEM、把旧公钥留为 `jwt-public-old.pem`、打印需要执行的 Secret/配置/重启/清理命令。它**不**访问集群、不调用 kubectl、不删除 Secret key，也不做定时轮换。

后续如果要做全自动轮换，需要另外补：密钥托管（Vault/KMS/External Secrets）、双钥状态机、窗口计时与自动清理、失败自动回滚；这些都不在本次演练范围内。

## 8. 演练记录（2026-12-13）

本次为**本地密钥生成与加载**演练：只验证「脚本生成 → PEM 结构 → 旧公钥保留 → 新旧钥可被 OpenSSL/Java 解析 → 回滚命令可读」，**未连接集群、未改动 `docker/keys/` 下真实密钥**，Secret/Deployment 相关命令只做文档核对，未执行。集群侧步骤（§3.3–§3.5、§4、§5）仍以本文其他章节为准。

### 8.1 时间与环境

| 项 | 值 |
| --- | --- |
| 演练时间 | 2026-12-13 00:56–01:01（Asia/Shanghai, UTC+08:00） |
| 主机 | Windows 11（NT 10.0.26300） |
| PowerShell | Windows PowerShell 5.1.26100.10248（主执行路径）；PowerShell 7.7.1（兼容性复测） |
| Java | OpenJDK 25+36-LTS |
| OpenSSL | OpenSSL 3.5.4（Git for Windows 自带） |
| 临时目录 | `E:\data\Temp\jwt-rotation-drill-record`（演练后已删除，未进仓库） |
| 仓库 | `D:\tjxj\TJ_Project_Api`，`master` |

### 8.2 生成命令

Windows PowerShell 5.1 在本机直接执行 `& .\scripts\rotate-jwt-keys.ps1` 会被执行策略拒绝（见 §8.6 第 1 条），所以按下文方式执行；参数与 §3.2 相同，只是把 `-OutDir` 指向临时目录：

```powershell
Set-Location D:\tjxj\TJ_Project_Api
$drill = Join-Path $env:TEMP 'jwt-rotation-drill-record'
$run = { powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\rotate-jwt-keys.ps1 @args }

& $run -DryRun -OutDir $drill   # 只看计划：不建目录、不写文件
& $run -OutDir $drill           # 第一次生成（目录不存在，无 jwt-public-old.pem）
& $run -OutDir $drill -Force    # 第二次生成：旧公钥落为 jwt-public-old.pem
& $run -OutDir $drill -Force    # 第三次：验证旧 jwt-public-old.pem 的归档行为
```

`-OutDir` 不传时默认写 `docker/keys`；演练不传默认值，避免碰真实密钥。

### 8.3 生成文件

第一次生成（无 `jwt-public-old.pem`）：

| 文件 | 大小 | sha256 前 16 位 |
| --- | --- | --- |
| `jwt-private.pem` | 1732 B | `216FF2C9DB97F087` |
| `jwt-public.pem` | 460 B | `51EA0B9ED5F994CB` |

第二次生成（`-Force`）：

| 文件 | 大小 | sha256 前 16 位 | 说明 |
| --- | --- | --- | --- |
| `jwt-private.pem` | 1732 B | `FE553811376D862A` | 新私钥（PKCS#8） |
| `jwt-public.pem` | 460 B | `47906682DE350BB4` | 新公钥（X.509） |
| `jwt-public-old.pem` | 460 B | `51EA0B9ED5F994CB` | 等于第一次公钥，旧钥被正确保留 |

- 两次运行都输出 `PEM check: OK (PKCS#8 private / X.509 public, RSA-2048)`；
- 第三次 `-Force` 把旧的 `jwt-public-old.pem` 归档为 `jwt-public-old.20261213-010017.pem`，没有静默覆盖；
- `-DryRun` 未创建目录、未写文件；不带 `-Force` 的重跑按预期拒绝覆盖并以退出码 1 结束。

### 8.4 双钥加载验证方法

#### 8.4.1 OpenSSL

```powershell
$ossl = 'E:\Git\usr\bin\openssl.exe'
& $ossl pkey -in $drill\jwt-private.pem -check -noout
& $ossl rsa  -in $drill\jwt-private.pem -check -noout
& $ossl pkey -pubin -in $drill\jwt-public.pem     -text -noout
& $ossl pkey -pubin -in $drill\jwt-public-old.pem -text -noout
```

实际输出：`Key is valid`、`RSA key ok`，新旧公钥都是 `Public-Key: (2048 bit)`。再把私钥 `-pubout` 得到的 DER 与两份公钥的 DER 比对：新公钥一致、旧公钥不一致，说明「新旧钥都能解析但互不相同」。

#### 8.4.2 Java（与 `RsaKeyLoader` 同一加载方式）

按 `tj-auth` 的 `RsaKeyLoader` 逻辑写一次性校验程序（放临时目录，不进仓库）：去 PEM 头尾、`replaceAll("\\s","")`、Base64 解码，用 `KeyFactory.getInstance("RSA")` + `PKCS8EncodedKeySpec` / `X509EncodedKeySpec` 加载，再用 `SHA256withRSA` 做签名/验签：

```java
// 关键片段
KeyFactory kf = KeyFactory.getInstance("RSA");
PrivateKey priv = kf.generatePrivate(new PKCS8EncodedKeySpec(pemDer("jwt-private.pem", "PRIVATE KEY")));
PublicKey  pub  = kf.generatePublic(new X509EncodedKeySpec(pemDer("jwt-public.pem", "PUBLIC KEY")));
PublicKey  old  = kf.generatePublic(new X509EncodedKeySpec(pemDer("jwt-public-old.pem", "PUBLIC KEY")));
// 私钥签名 → 新公钥验签、旧公钥验签；用 (modulus, publicExponent) 推导公钥并与 pub 比对
```

实际输出：

```text
JAVA-KEY-CHECK OK
  private   PKCS#8 RSA-2048, e=65537, fp=5844F6457EE485A5
  public    X.509  RSA-2048, fp=5844F6457EE485A5
  old public X.509 RSA-2048, fp=D5F5E096FA7BB305
  pair(jwt-private <-> jwt-public) = match
  sign/verify(new) = true, sign/verify(old public) = false
  old != new = true
```

#### 8.4.3 集群侧（本次未执行）

真实演练时按 §3.5 验证：Secret 同时含 `private_key.pem` / `public_key.pem` / `previous_public_key.pem`；auth 启动日志出现两把公钥的指纹；`curl -s http://127.0.0.1:10011/v2/jwks` 返回 2 把 key（新旧 `kid`）；旧 refresh token 在窗口内仍能换发新 token；窗口结束后 JWKS 回到 1 把。

### 8.5 回滚步骤（只做命令核对，未实际执行）

以 §3.1 的 `backup\jwt-rotation-<时间戳>\` 为准，最短路径：

```powershell
# 1) Secret 恢复成轮换前的一对（同时去掉 previous key）
kubectl -n tj create secret generic gateway-signing-key `
  --from-file=private_key.pem="$backup\jwt-private.pre.pem" `
  --from-file=public_key.pem="$backup\jwt-public.pre.pem" `
  --dry-run=client -o yaml | kubectl apply -f -
kubectl -n tj patch secret gateway-signing-key --type=json `
  -p='[{"op":"remove","path":"/data/previous_public_key.pem"}]'

# 2) 去掉 previous 环境变量并滚动
kubectl -n tj set env deployment/auth-service TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH-
kubectl -n tj rollout restart deployment/auth-service
kubectl -n tj rollout status deployment/auth-service --timeout=180s

# 3) 本地部署副本回退，避免后续部署脚本用新钥重建 Secret
Copy-Item "$backup\gateway-jwt-private.pre.pem" docker\keys\gateway-jwt-private.pem -Force
Copy-Item "$backup\gateway-jwt-public.pre.pem"  docker\keys\gateway-jwt-public.pem -Force
```

要点：`kubectl apply` 对 Secret 的 `data` 是**合并**语义，三 key 清单覆盖不了 `previous_public_key.pem`，必须显式 `patch` 删除；回滚后新钥签发的 token 会失效（§4），轮换前签发的旧 token 继续可用。

### 8.6 本次发现与处理

1. **本机执行策略**：Windows PowerShell 5.1 把仓库路径下的 `.ps1` 判为未签名脚本（`Get-ExecutionPolicy` 为 `RemoteSigned`，文件没有 `Zone.Identifier`，`Unblock-File` 无效），直接 `& .\scripts\...` 报 “is not digitally signed”。处理：按 §3.2 用 `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\rotate-jwt-keys.ps1 ...`；脚本无需改。PowerShell 7.7.1 可直接执行。
2. **写前校验（脚本已修）**：原脚本先 `Move-Item` 覆盖 `jwt-*.pem`、再做 PEM 结构校验；编码异常时校验会失败，但目标文件已经被覆盖，与 §3.2 原先「生成或自检失败时不会覆盖目标文件」不符。已改为在临时文件上先跑 `Test-PemFile`，通过后才 `Move-Item`，§3.2 的表述也已改成与实现一致。
3. **PS 5.1 的 DER 分支**：.NET Framework 4.8 没有 `RSA.ExportPkcs8PrivateKey`，脚本走手写 DER 分支；本次 PS 5.1 生成的两把钥都通过 OpenSSL 与 Java 校验，说明编码正确；PS 7 走现代导出 API，同样通过。
4. **路径**：`-OutDir` 相对路径按当前目录解析、含空格路径按字面处理；演练中 `.\rel-jwt-drill` 与 `"jwt rotation drill"` 都正确落盘，没有发现问题。

### 8.7 结论

本地演练通过：脚本在 PowerShell 5.1 与 7.7.1 下都能生成合法 RSA-2048 密钥对；`-Force` 能保留/归档旧公钥；生成的 PEM 可被 OpenSSL 3.5.4 和 Java 25 按 `RsaKeyLoader` 的方式解析，签名/验签配对正确，新旧钥互不相同。集群侧变更与回滚本次只做文档核对，真实窗口仍需按 §3–§5 执行并保留 §3.1 备份。

## 9. 演练检查清单

逐项打勾；第 2–5 项已在 2026-12-13 本地演练验证，第 1、6–8 项需在真实环境执行（第 1 项备份真实 Secret/Deployment 只能在集群上做）：

| # | 检查项 | 通过标准 |
| --- | --- | --- |
| 1 | 备份完成 | Secret YAML、auth-service 的 Deployment YAML、`docker\keys\jwt-private.pem` / `jwt-public.pem` / `gateway-jwt-*` 都在 `backup\jwt-rotation-<时间戳>\`；目录不进 git |
| 2 | `-DryRun` 与预期一致 | 不创建目录、不写文件；目标已存在时提示需要 `-Force` |
| 3 | 生成结果齐全 | `jwt-private.pem`、`jwt-public.pem` 存在；第二次及以后还有 `jwt-public-old.pem`，且其 sha256 等于轮换前的 `jwt-public.pem` |
| 4 | PEM 与配对 | `openssl pkey -check` / `openssl rsa -check` 通过；Java 按 `RsaKeyLoader` 加载成功；私钥导出的公钥与 `jwt-public.pem` 的 DER 相同、与 `jwt-public-old.pem` 不同 |
| 5 | 旧钥归档 | 连续两次 `-Force` 时，旧 `jwt-public-old.pem` 归档为带时间戳文件，没有被静默覆盖 |
| 6 | 部署副本同步 | `gateway-jwt-private.pem` / `gateway-jwt-public.pem` 的 sha256 与新的 `jwt-private.pem` / `jwt-public.pem` 一致（否则 `k8s\generate-security-secrets.ps1` 会用旧钥重建 Secret） |
| 7 | 双钥生效 | Secret 三个 key 齐全；auth 日志出现两把公钥指纹；`/v2/jwks` 返回 2 把 key（新旧 `kid`）；旧 refresh token 在窗口内仍能换发新 token，且新 token 的 `kid` 为新钥 |
| 8 | 回滚与清理 | §4 回滚命令可执行（可先用 `--dry-run=client` 核对清单）；窗口结束按 §5 删除 `previous_public_key.pem`、`TJ_AUTH_JWT_PREVIOUS_PUBLIC_KEY_PATH` 和本地旧钥/备份，`/v2/jwks` 回到 1 把 |

## 10. 参考

- [认证配置与双钥验签](authentication.md)
- [密码学算法与 JWKS/kid 派生](crypto-algorithms.md)
- [Kubernetes 部署与 Secret 创建](../deployment/kubernetes.md)
- [Spring Security 实现中的轮换边界](spring-security-impl.md)
- [scripts/rotate-jwt-keys.ps1](../../scripts/rotate-jwt-keys.ps1)


## 11. 集群双钥换钥演练记录（2026-12-13，kind）

在 kind 集群上完成一次"新钥上线、旧钥并行"的演练，验证 JWKS 同时发布两把钥匙、auth/gateway 滚动重启后仍可用。

### 11.1 步骤

1. 备份：`kubectl -n tj get secret gateway-signing-key -o json > secret-backup.json`，并导出 `old-private.pem` / `old-public.pem`。
2. 生成新钥：`powershell -File scripts/rotate-jwt-keys.ps1 -OutDir <dir> -Force`（jwt-private.pem / jwt-public.pem）。
3. 更新签名 Secret：`kubectl -n tj create secret generic gateway-signing-key --from-file=private_key.pem=... --from-file=public_key.pem=... --dry-run=client -o yaml | kubectl apply -f -`。
4. 旧公钥单独 Secret：`gateway-old-public-key`（`public_key.pem`），挂载到 auth 的 `/run/secrets/gateway-old-key`。
5. 给 auth 增加 `SPRING_APPLICATION_JSON={"tj":{"auth":{"jwt":{"previousPublicKeyPath":"file:/run/secrets/gateway-old-key/public_key.pem"}}}}`，滚动重启 auth。
6. 滚动重启 gateway（触发 JWKS 刷新）。

### 11.2 验证证据

- `curl http://127.0.0.1:10011/v2/jwks` 返回 **2 个 key**（新钥 `2YkK...` + 旧钥），`kty` 计数 = 2。
- `auth-service`、`gateway-service` pod 均 `1/1 Running`，rollout 成功。
- 旧 token 的端到端验收未做（登录需要 DPoP proof，演练脚本未接）；由 `JwtTokenVerifierTest#verifyWithPreviousKey` 与 auth `JwtIssuer` 双钥单测覆盖。

### 11.3 回滚

1. `kubectl apply -f secret-backup.json` 恢复 `gateway-signing-key`。
2. 移除 auth deployment 上的 `SPRING_APPLICATION_JSON` 与 `gateway-old-key` 挂载，滚动重启。
3. 删除 `gateway-old-public-key` Secret。

### 11.4 清理窗口

观察一个 access token TTL（30 分钟）+ refresh TTL 窗口后，再删除旧公钥挂载与 Secret；期间保持双钥可验签。