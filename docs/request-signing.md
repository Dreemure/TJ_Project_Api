# 请求签名协议（DPoP）

> 适用：**用户端门户（Protal）、管理后台（Admin）→ Java 网关**。
>
> ⚠️ **小程序不在本协议范围内**。小程序由**独立的 Elysia 服务**承接（不走 Java 网关），
> **不做请求签名**，理由见 §7，另见 `docs/security-posture.md`。
>
> 本文只讲**应用层持有证明**；报文的保密与完整性由 HTTPS 负责。
> 证书与 CA 的概念见文末附录（§9）。
>
> 算法全景（ES256 与 RSA 分别用在哪一层）见 [`crypto-algorithms.md`](crypto-algorithms.md)。

## 0. DPoP 要解决什么

JWT 是 **bearer token**：谁拿着它，谁就是主人。token 一旦泄露（XSS、日志、本地存储被读），
攻击者直接拿它发请求，服务端分辨不出真假。

DPoP（RFC 9449，Demonstrating Proof of Possession）在 token 之外再加一层：
**每个请求都带一份"持有证明"**——用客户端自己的私钥签出来，服务端用**同一份 proof 里内嵌的公钥**验。
于是 **token 被偷了，没有私钥就签不出 proof，token 等于作废**。

> 类比：token 是门禁卡号，谁抄到谁进；DPoP 让门禁还要验指纹。
> 卡泄露了，但指纹（私钥）没泄露，还是进不去。

落地到本项目：

| 环节 | 做法 |
|:--|:--|
| 私钥 | 浏览器 Web Crypto 生成 P-256 密钥对，私钥留 `localStorage`（PKCS#8），**永不上传** |
| 公钥 | **不登记**：每份 proof 的 header 里自带 `jwk`，服务端用它验签、并算出指纹 `jkt` |
| 绑定 | 登录时 auth 把 `cnf = {"jkt": ...}` 写进 access/refresh token |
| 证明 | 每个请求带一个 `DPoP` 头，内容是 JWT（§2）；业务请求额外带 `ath` |
| 校验 | auth 校验登录/刷新（§4.1）；网关校验业务接口（§4.2） |

## 1. 三条链路

| 场景 | 端点（门户/管理端） | proof | 服务端做什么 |
|:--|:--|:--|:--|
| **登录** | `POST /auth/v2/accounts/login`、`/admin/login` | 不带 `ath` | auth 验 proof，签发 access + refresh，两者都写 `cnf.jkt` |
| **业务请求** | `/search/**`、`/course/**`、`/learning/**`、`/trade/**`、`/pay/**` 等（网关 includePaths） | 带 `ath` | 网关验 proof、`ath`，并核对 token 的 `cnf.jkt` 与 proof 一致（§4.2） |
| **刷新** | `POST /auth/v2/accounts/refresh`、`/admin/refresh` | 不带 `ath` | auth 验 proof，并核对 refresh token 绑定的 `jkt` 是否与本次 proof 一致 |

> 登录/刷新端点由 auth 强制要求 proof（`tj.auth.dpop.required`，默认 `true`）；
> 网关侧是否强校验由 `tj.sign.enabled` 控制（默认 `false`，见 §6）。

## 2. proof 的结构

`DPoP` 头是一个 JWT，和普通 JWT 一样三段：`header.payload.signature`，只是 header 里必须带公钥。

### 2.1 header

```json
{
  "typ": "dpop+jwt",
  "alg": "ES256",
  "jwk": { "kty": "EC", "crv": "P-256", "x": "...", "y": "..." }
}
```

`jwk` 里放的是客户端公钥的完整参数，按钥匙类型取字段：

| 字段 | 含义 | EC（P-256） | RSA |
|:--|:--|:--|:--|
| `kty` | 钥匙类型 | `"EC"` | `"RSA"` |
| `crv` | 曲线（EC 专用） | `"P-256"` | — |
| `x` / `y` | 点的横纵坐标（Base64url） | ✅ | — |
| `n` / `e` | 模数 / 指数 | — | ✅ |
| `d` | **私钥**标量（有它就是私钥） | 可选 | 可选 |
| `kid` | 钥匙编号（多把钥匙时区分） | 可选 | 可选 |
| `alg` / `use` / `key_ops` | 用途提示（签名 / 加密） | 可选 | 可选 |

本协议的 proof 只接受 **EC P-256 公钥**（`kty=EC`、`crv=P-256`、`x`/`y` 各 32 字节），其他类型一律 401；
`d` 不会出现在 proof 里——私钥不出浏览器。

### 2.2 payload

```json
{
  "htm": "GET",
  "htu": "/course/v2/courses/1",
  "iat": 1765000000,
  "jti": "9f86d081884c7d659a2feaa0c55ad015",
  "ath": "m9b3Xc..."
}
```

| 字段 | 取值规则 |
|:--|:--|
| `htm` | **大写**的 HTTP 方法。服务端必须与真实请求方法逐字相等 |
| `htu` | 浏览器实际请求的**路径**（含 `/auth` 前缀也可）。网关按 `request.path` 比对；auth 先去掉 `/auth` 前缀再按 `/v2/accounts/...` 比对 |
| `iat` | 签发时刻的 Unix **秒**。与服务器时间偏差超过 **300 秒**即拒绝 |
| `jti` | 一次性随机串（16 字节随机数的 hex 或 Base64url）。**同一 `jti` 在时间窗内只允许用一次** |
| `ath` | `Base64url(SHA-256(access token 原文))`。**登录/刷新不带**；业务请求必带 |
| `jwk` | 公钥 JWK，`kty` / `crv` / `x` / `y` 四个字段；服务端由它算指纹 `jkt` |

### 2.3 编码与签名

- 三段都用 **Base64url（无 padding）**；
- 签名算法 **ES256**（ECDSA P-256 + SHA-256），签名段是 **IEEE P1363（raw r‖s，64 字节）**——
  Web Crypto 的 ECDSA 输出本来就是 P1363；Java 侧用 `SHA256withECDSA` 验签（它吃 DER，需要转换）；
- 签名的内容是 **`header.payload` 的原文**（Base64url 两段以 `.` 连接）。客户端用固定键序序列化即可，
  服务端解析 JSON 后按 claim 做语义校验，不依赖原始字节顺序。

> `jkt` 是 RFC 7638 的 JWK 指纹：对 `{"crv","kty","x","y"}` 按固定键序算 SHA-256，再 Base64url。
> 它把"一把公钥"压缩成稳定的短字符串，token 里的 `cnf.jkt` 指的就是它。

## 3. 客户端（浏览器）行为

1. **首次使用**：`crypto.subtle.generateKey` 生成 P-256 密钥对；私钥导出为 PKCS#8、Base64url 存
   `localStorage`，公钥导出为 JWK 也存本地。**私钥不出浏览器**。
2. **登录**：生成 proof（无 `ath`），带 `DPoP` 头请求登录接口；成功后拿到 access token
   （响应体）与 refresh token（HttpOnly Cookie），token 里已带 `cnf.jkt`。
3. **业务请求**：每次请求生成新的 proof：`iat` 用当前秒、`jti` 新随机值、
   `ath = Base64url(SHA-256(access token))`；由 axios 拦截器统一挂 `DPoP` 头。
4. **刷新**：refresh 请求同样带 proof（无 `ath`，因为 access token 已过期）；
   refresh token 在 HttpOnly Cookie 里，JS 读不到，只靠 Cookie 带过去。
5. **不再调用公钥登记**：`POST /auth/v2/sign-keys` 与 `user_sign_key` 表不再参与本协议
   （公钥随 proof 内嵌）。旧接口保留代码，但客户端不再使用。

> 非安全上下文（`http://` 且非 `localhost`）没有 `crypto.subtle`，生成不了 proof——
> 登录与业务请求都会 401。这只适合调试，不要再回退成"无签名直发"。

## 4. 服务端校验

原则同旧版：**先便宜后昂贵**，且对外**不区分**失败细节（防枚举/防探测）。

### 4.1 auth：登录与刷新

| # | 检查 | 失败结果 |
|:--|:--|:--|
| 1 | 取 `DPoP` 头；`tj.auth.dpop.required=true` 时缺失即拒绝 | 401「缺少 DPoP 证明」 |
| 2 | 解析 JWT 结构 → 取 `jwk` → 验签（`DpopUtils.parseAndVerify`） | 401「DPoP 证明无效」 |
| 3 | `htm == POST` | 401「请求方法不匹配」 |
| 4 | `htu` 去掉 `/auth` 前缀后 == 本端点路径（登录 `/v2/accounts/login`、刷新 `/v2/accounts/refresh` 等） | 401「请求地址不匹配」 |
| 5 | `|now - iat| <= tj.auth.dpop.window-seconds`（默认 300） | 401「已过期或签发时间无效」 |
| 6 | Redis `SETNX dpop:jti:{jkt}:{jti}`，TTL = 窗口秒数；已存在即重放 | 401「已被使用，疑似重放」 |
| 7 | 登录：把 `jkt` 写进 `cnf` 后签发；刷新：读 `jwt:dpop:{jti}` 里存的 `jkt`，必须等于本次 proof 的 `jkt` | 401「令牌未绑定该客户端」 |

> 第 7 步的顺序：**先验 proof 再读 refresh Cookie**，所以缺 proof 时返回 401 而不是"登录超时"，语义更准确。

### 4.2 gateway：业务请求

`@ConditionalOnProperty(tj.sign.enabled=true)` 的 `DpopFilter`，位置在请求 ID 过滤器之后、
JWT 鉴权过滤器之前（`HIGHEST_PRECEDENCE + 10`）。流程：

| # | 检查 | 失败结果 |
|:--|:--|:--|
| 1 | `shouldVerify(path, method)`：OPTIONS 放行、excludePaths 放行、未命中 includePaths 放行、`enabled=false` 直接放行 | 放行（不校验） |
| 2 | 取 `DPoP` 头与 `Authorization`（兼容 `Bearer ` 前缀与裸 token），缺任一即拒绝 | 401 `{"code":401,"msg":"缺少 DPoP 证明/访问令牌"}` |
| 3 | `parseAndVerify(proof)`：结构 + 签名 | 401「DPoP 证明校验失败」 |
| 4 | `htm == request.method` | 401 |
| 5 | `htu` 取路径（带 scheme/host 时取 URI 的 rawPath）== `request.path` | 401 |
| 6 | `|now - iat| <= timestampWindowSeconds`（默认 300） | 401 |
| 7 | `ath` 非空且 == `Base64url(SHA-256(access token))` | 401 |
| 8 | `JWT.decode(access token)`（只解码不验签）：`tokenType == access` 且 `cnf.jkt == proof.jkt` | 401「令牌与 DPoP 证明不匹配」 |
| 9 | Redis `SETNX dpop:jti:{jkt}:{jti}`，TTL = `max(iat + window - now, 1)` 秒；已存在即重放 | 401「请求已被使用过（jti 重复）」 |
| 10 | 通过后把 `jkt` 写入 exchange attribute，交给后续链路 | — |

> 第 8 步只解码、不验签；**真正的 token 验签在第 10 步之后**由 `JwtAuthenticationFilter` 完成。
> `JwtAuthenticationFilter` 验签通过后还会再比对一次"proof 的 `jkt` == token 的 `cnf.jkt`"，
> 形成纵深防御：任何一条链路放过了不匹配的 proof，都会被拦下。

### 4.3 Redis 键

| key | 值 | TTL | 写入方 | 用途 |
|:--|:--|:--|:--|:--|
| `dpop:jti:{jkt}:{jti}` | `1` | auth：窗口秒数；网关：`max(iat + window - now, 1)` | auth / gateway | 防同一 proof 重放 |
| `jwt:dpop:{jti}` | `jkt` | refresh token 的 TTL | auth（签发 refresh 时） | 校验刷新请求是否来自同一把钥匙 |

### 4.4 配置项

| 配置 | 默认 | 说明 |
|:--|:--|:--|
| `tj.auth.dpop.required` | `true` | auth 的登录/刷新是否必须带 proof；`false` 时无 proof 按"不绑定"处理 |
| `tj.auth.dpop.window-seconds` | `300` | auth 的 `iat` 时间窗，同时是 jti 去重 TTL |
| `tj.sign.enabled` | `false` | 网关是否启用 DPoP 校验（默认关闭，本地联调可不开） |
| `tj.sign.include-paths` | `/search/**`、`/course/**`、`/learning/**`、`/trade/**`、`/pay/**` | 需要 proof 的业务路径 |
| `tj.sign.exclude-paths` | 登录/刷新/JWKS/支付回调/错误页等 | 白名单 |
| `tj.sign.timestamp-window-seconds` | `300` | 网关的 `iat` 时间窗 |

## 5. 与标准 DPoP（RFC 9449）的差异

本协议是 **RFC 9449 的落地实现**，但**不是逐字标准**。一致与差异写清楚，将来对接标准 AS/RS 时改哪里一目了然。

### 5.1 一致的部分

| 标准 DPoP | 本项目 |
|:--|:--|
| proof 是 JWT：`typ=dpop+jwt`，header 内嵌 `jwk` | 相同 |
| 与方法/路径/时间绑定：`htm` / `htu` / `iat` | 相同 |
| 一次性 `jti` 防重放 | 相同（Redis SETNX） |
| `ath` 绑定 access token，`cnf.jkt` 绑定客户端钥匙 | 相同 |
| 失败统一 401 | 相同 |

### 5.2 差异与原因

| 项 | RFC 9449 | 本项目 | 原因 |
|:--|:--|:--|:--|
| nonce 挑战 | 服务端可下发 `DPoP-Nonce`，客户端下个请求带回 | 不做挑战，靠 `iat` 窗口 + `jti` 去重 | 自有 AS，少一轮交互；重放防护等价 |
| `htu` 校验 | 与完整外部 URL 一致 | 只比对 path | 网关在反向代理后拿不到可靠的外部 origin |
| refresh token 绑定 | RFC 未规定（OAuth 2.1 仍在讨论） | 项目自定 `jwt:dpop:{jti}` 绑定 | 补齐"refresh 被偷也能用"的缺口 |
| `ath` 要求 | 携带 access token 的请求都带 | 登录/刷新不带，业务请求必带 | 登录时还没有 access token |
| token 类型头 | `token_type: DPoP` 等元数据 | 无；直接以 `cnf` claim 表达绑定 | 自有 JWT，不对外暴露标准 token endpoint |
| 错误语义 | `WWW-Authenticate: DPoP error="invalid_dpop_proof"` | 统一 401 JSON | 前端统一处理，简化 |

### 5.3 为什么保持"够用的标准子集"

1. **自有前端 + BFF**：没有第三方客户端需要对接，不需要完整的 OAuth AS/RS 元数据；
2. **减少依赖**：服务端不引入 JOSE 库构造 proof，验签只用 JDK 的 ECDSA + 现成的 JSON 解析；
3. **收益优先**：持有证明 + token 绑定是核心收益，nonce 挑战等属于增量加固，留到需要时再加。

## 6. 覆盖范围与限制

- **网关只校验 includePaths**：`/search/**`、`/course/**`、`/learning/**`、`/trade/**`、`/pay/**`
  之外的接口只有 JWT 验签、没有持有证明——与旧协议覆盖范围一致。
- **小程序与 BFF 转发不参与**：小程序走 Elysia BFF，BFF 转发到网关的请求不带 proof；
  一旦开启 `tj.sign.enabled`，这些被 includePaths 覆盖的接口会 401。本地默认关闭，生产开启前需要把 BFF 侧补上或调整 includePaths。
- **不防"客户端被完全控制"**：私钥存在浏览器里，XSS 可读取。RFC 9449 对此明确 out of scope，
  这是所有浏览器端签名的共同上限。
- **时钟同步**：300 秒窗口要求客户端时间不能偏差过大，错误信息里要提示"检查设备时间"。
- **jti 存储成本**：每个请求一条 Redis key，TTL 最长 2×300 秒；按 1 万 QPS 估算常驻约 300 万条，
  到那个量级应改为分片或缩短窗口。
- **jti TTL 的亚秒级边界**：`now` 按秒截断、Redis 过期按毫秒，TTL 恰等于
  `iat + 300 - now` 时，"该请求仍合法的最后一刻"与"key 过期"可能落在同一秒里；
  残余窗口 ≤ 1 秒，要彻底消掉得多留 1 秒余量或把时间戳改成毫秒。
- **不覆盖报文完整性**：proof 只证明"请求是谁发的"，body 的完整性由 HTTPS 负责。

## 7. 为什么小程序不走本协议（重要，别再把它加回来）

小程序**技术上可以**做同样的签名，但**不该做**，原因不是懒：

| DPoP 类签名的防护目标 | 小程序现实 | 结论 |
|:--|:--|:--|
| token 被盗后无法使用（因为缺私钥） | 私钥与 token 存在**同一个 `Storage`** 里，一起被偷 | ❌ 防护归零 |
| 私钥不可导出 / 有硬件保护 | 小程序**没有**硬件密钥后端（无 Keychain/Keystore/TEE），`Storage` 是明文 | ❌ 做不到 |
| 绑定到特定设备 | 能读到 Storage 的攻击者同样能读到私钥 | ❌ 无差别 |

**本质**：签名能挡的是"token 泄露了但私钥没泄露"。小程序里这两样**必然一起泄露**，
所以它只增加复杂度、不增加安全。

小程序该用的是（且与它的威胁模型匹配）：

| 手段 | 作用 |
|:--|:--|
| HTTPS + **证书固定** | 挡中间人 |
| 微信登录（`code2session` + 手机号） | **身份来自微信**，不靠客户端自证 |
| **短 TTL token + refresh 轮换** | 限制泄露窗口 |
| 服务端行为风控（频次、越权检测） | 检测而不是阻止异常调用 |

> 将来若出**原生 App**（有 Keychain/Keystore + 生物识别），那时上 DPoP 才有实际意义 ——
> 它能真正防住"手机丢失后 token 被提取"。那时把本协议扩到那一端即可。

## 8. 密钥与令牌生命周期

| 事件 | 行为 |
|:--|:--|
| 换钥匙 | 清掉旧密钥（`localStorage`），生成新钥匙 → 新 `jkt` → 旧 token 的 `cnf.jkt` 不匹配 → 401 → 重新登录 |
| 登录 | 签发 access + refresh，`cnf.jkt` = 本次 proof 的 `jkt` |
| 刷新 | access/refresh 都继续带同一 `jkt`；旧 refresh 按现有轮换规则失效 |
| 登出 | access 自然过期 + auth 撤销会话；refresh 被消费 |
| 吊销 | 本协议没有"公钥登记表"可吊销；令牌撤销走 auth 现有会话机制 |

> 注意：token 里 `cnf.jkt` 绑定的是"登录时出示的那把钥匙"。用户换浏览器/清缓存后，
> 旧 token 的 `jkt` 与现钥匙不匹配，只能重新登录——这是设计预期，不是故障。

## 9. 附：CA 与证书概念

> 本节只讲概念，不涉及部署：入口是否启用 HTTPS、证书怎么配置，不在本文范围。

### 9.1 证书就是一张"证件"

| 内容 | 例子 | 为什么需要 |
|:--|:--|:--|
| **Subject**（主体） | `CN=api.example.com` | 证明"这个公钥属于这个身份" |
| **Subject Public Key** | 公钥本身（SPKI） | 验证方用它验签名 / 做密钥交换 |
| **Issuer**（签发者） | CA 的名字 | 告诉验证方"该去哪个信任根找盖章的人" |
| **签名** | CA 用私钥对整张证书签名 | 防伪造与篡改 |
| **有效期** | 起止时间 | 过期即失效，强制轮换 |
| **扩展** | SAN（域名）、EKU（用途）、`basicConstraints`（能否当 CA） | 限定"能干什么、给谁用" |

"盖章"就是 **CA 用自己的私钥对证书签名**。验证方信任 CA 的私钥，就信任这张证书里的公钥。

### 9.2 信任链：验得到 ≠ 可信

- 证书通常**成链**：根 CA → 中间 CA → 叶证书，每一层都是上一层签的；
- 浏览器/系统内置一个**信任库**（根 CA 列表），信任的起点在那里；
- 验证方做三件事：**签名能验到可信根**、**主体/有效期/用途符合**、**持有者能证明私钥**（TLS 握手里用叶证书私钥签名，叫 `CertificateVerify`）；
- 缺任何一条，连接就被拒绝（证书过期、域名不符、用途不对，都是在这一步失败）。

### 9.3 一张证书的诞生（5 步）

1. 服务生成密钥对；
2. 用私钥对"身份信息"签名，生成 **CSR**（证书签名请求）；
3. **CA** 校验 CSR 里的身份信息，用自己的私钥签发证书；
4. 服务把证书（和私钥）部署到服务器；
5. 客户端连接时，服务器出示证书，客户端验链 + 验签名。

> 第 5 步是"叶证书证明自己"的地方；叶证书本身**不签发**别的证书
> （没有 `CA:TRUE`，`KeyUsage` 里没有 `keyCertSign`），这是它在链上的角色边界。

### 9.4 谁发证、哪些字段和算法有关

**签发者必须是独立、被预先信任的 CA**：公网用 Let's Encrypt / 商业 CA，内网用自建 CA
（cert-manager / Vault / step-ca）。服务之间**不能互相签** —— 那会形成循环信任，
且任何一台被攻破的服务都能伪造证书。

**"签发者（issuer）"是角色名，不是实体名**：证书的签发者是 CA，JWT 的签发者是 `auth`（`iss` 声明）。两者的**信任来源不同**——证书靠"根 CA 被预装进信任库"，令牌靠"验证方预配了 auth 的公钥（JWKS）"。所以 `auth` 不是 CA，也不能因为"都叫签发者"就把两者混为一谈。

| 字段 | 属于谁 | 说明 |
|:--|:--|:--|
| `signatureAlgorithm` | **CA 的钥匙** | 如 `sha256WithRSAEncryption`（等价于 JWT 里的 RS256 填充） |
| `subjectPublicKey` | **叶证书自己的钥匙** | 可以是 EC P-256，与 CA 的 RSA 不矛盾 |
| `SAN` | 持证方 | 覆盖哪些域名 |
| `EKU` | 持证方 | 允许的用途（如 `serverAuth`） |
| `basicConstraints` | 持证方 | 能否当 CA 继续签发（叶证书为 `false`） |

证书层和 JWT 层各自选算法（见 [`crypto-algorithms.md`](crypto-algorithms.md)），互不影响。

### 9.5 PEM 文件里装的是什么

PEM 只是“Base64 文本 + 头尾行”的**容器**，不是一种算法，也不是一种钥匙。里面装什么，看 `BEGIN` 那行：

| 头尾行 | 里面装的东西 | 有私钥吗 | 用途 |
|:--|:--|:--:|:--|
| `BEGIN PRIVATE KEY` | 私钥（PKCS#8） | 有 | 签名、解密 |
| `BEGIN RSA PRIVATE KEY` | 私钥（PKCS#1 老格式） | 有 | 同上 |
| `BEGIN EC PRIVATE KEY` | 私钥（SEC1 老格式） | 有 | 同上 |
| `BEGIN PUBLIC KEY` | 公钥（SPKI） | 没有 | 验签、加密 |
| `BEGIN CERTIFICATE` | 证书（X.509） | 没有 | 证明公钥属于某个身份 |
| `BEGIN CERTIFICATE REQUEST` | CSR（证书请求） | 没有 | 提交给 CA 申请证书 |

同一份内容还可以是 **DER**（纯二进制）编码；PEM 只是把它 Base64 化并加上头尾行。扩展名（`.pem` / `.key` / `.crt`）只是习惯，判断内容只看 `BEGIN` 行。

**一张证书 PEM 里封着**：

- `subjectPublicKey`：你的公钥；
- `subject` / `SAN`：你的身份（域名、服务名）；
- `issuer`：签发者（CA）的名字；
- **CA 的签名**：证明这张证书被 CA 签过。

证书里**没有 CA 的公钥和 CA 证书本身**，只有 CA 的名字与签名；验证时到信任库里找对应的根证书来配。

把 CA 证书和你的证书**串在同一个文件**里（常见 `fullchain.pem`），文件里才会有多张 `BEGIN CERTIFICATE`：第一张是你的，后面是中间 CA 的（含 CA 公钥）。要让对方“信到根”，通常要给出完整的这条链。

> 项目落点：`tj-auth/.../keys/` 下的 `private_key.pem` / `public_key.pem` 是**钥匙**，不是证书；TLS 的 `tls.crt` 才是证书，`tls.key` 是配套私钥；需要链时另加 `ca.crt` / `fullchain.pem`。

### 9.6 一句话

**证书是证件，CA 是发证机关；请求签名证明"这个请求是谁发的"，证书证明"这个连接对面是谁"，两者各管各的。**
