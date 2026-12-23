# 密码学算法清单：ES256、RS256 分别用在哪

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：ES256 / RS256 的分层与命名、签名流程、JWK/JWKS 与密钥文件结构；轮换操作见 [key-rotation.md](key-rotation.md)。

> 这份文档只回答三个问题：
>
> 1. 项目里用了几套密码学，各管什么？
> 2. `RSA`、`RSASSA`、`RS256` 这些名字到底指什么？
> 3. 换算法、换密钥时，要动哪些地方？
>
> 相关文档：[请求签名协议](request-signing.md) · [密钥轮换演练](key-rotation.md)

---

## 0. 先建立直觉：一次登录，五步

不用先记名字，先看流程：

| # | 谁 | 做什么 | 用的算法 |
| :--- | :--- | :--- | :--- |
| 1 | 客户端 | 首次生成一对密钥，公钥随每份 proof 内嵌（**不再登记**） | ES256 |
| 2 | 客户端 → 网关 | 每次请求带一个 DPoP proof（JWT），放 `DPoP` 头 | ES256 |
| 3 | 网关 | 用 proof 里内嵌的公钥验签，并核对 `ath` 与 `cnf.jkt` | ES256 |
| 4 | auth | 登录成功后，用 RSA 私钥签一个 JWT | RS256 |
| 5 | 客户端 → 网关 | 之后每个请求带 `Authorization: Bearer <jwt>`，网关验签 | RS256 |

再把整条连接包起来的，是 TLS（证书那一层）。

**所以三层各管一段：**

| 层 | 算法 | 证明什么 | 用在哪 |
| :--- | :--- | :--- | :--- |
| 请求签名 | **ES256**（ECDSA P-256 + SHA-256） | "这个请求是某台设备发的" | `DPoP` 头（proof JWT） |
| 令牌签名 | **RS256**（RSA + SHA-256） | "这个 token 是 auth 签的" | `Authorization: Bearer` |
| 传输加密 | TLS（叶证书 EC P-256，CA RSA-3072） | "这个连接对面是谁" | HTTPS（入口 TLS 当前默认关闭） |

> 网关侧对所有带访问令牌的请求**强制**校验 proof（无开关、无路径白名单）；登录/刷新的 proof 由 auth 强制（`tj.auth.dpop.required=true`）。

---

## 1. 三个名字：RSA、RSASSA、RS256

很多人卡在这里：`RS256` 看起来像把 `RSA` 和 `SHA-256` 拼起来的公式。不是。

它们是同一件事的三层叫法：

| 层 | 名字 | 是什么 |
| :--- | :--- | :--- |
| 钥匙类型 | **RSA** | 一套非对称密钥（n、e、d、p、q），既能加密也能签名 |
| 签名方案 | **RSASSA** | PKCS#1 标准给"用 RSA 做签名"这件事起的正式名字 |
| ↳ 老填充 | RSASSA-PKCS1-v1_5 | 确定性填充，**RS256 用的就是它** |
| ↳ 新填充 | RSASSA-PSS | 随机化填充，JWT 里叫 `PS256` |
| 算法代号 | **`RS256`** | RFC 7518 给"RSASSA-PKCS1-v1_5 + SHA-256"起的名字 |

读法：

- `RS` 来自 **RSASSA**，不是 "RSA + SHA" 的缩写；`256` 才是哈希位数。
- `PS256` 同样是 RSA 签名，只是换成 PSS 填充。
- `RSA-OAEP` / `RSA1_5` 是 RSA **加密**（JWE 用），跟 JWT 签名无关。
- 前缀只表示"哪个签名方案"（RS / PS / ES / HS），数字只表示"哪个哈希"。所以 RS256 和 ES256 的区别是钥匙类型，不是哈希。

**缩写对照：**

| 缩写 | 全称 | 说明 |
| :--- | :--- | :--- |
| RSA | **R**ivest–**S**hamir–**A**dleman | 1977 年三位发明者的姓氏 |
| RSASSA | **RSA S**ignature **S**cheme with **A**ppendix | 「附录型」：签名附在消息后面、不改消息本身（区别于"消息恢复"型签名） |
| PSS | **P**robabilistic **S**ignature **S**cheme | 概率型签名：每次填充带随机盐（Bellare–Rogaway，1996） |
| PKCS#1 | **P**ublic-**K**ey **C**ryptography **S**tandards #1 | RSA 实验室的标准，现收录为 RFC 8017；`v1_5` 指该标准的 1.5 版 |
| SHA-256 | **S**ecure **H**ash **A**lgorithm，256 bit | FIPS 180 定义的哈希函数 |
| JOSE | **J**SON **O**bject **S**igning and **E**ncryption | JWS（签名）/ JWE（加密）/ JWK（密钥）/ JWA（算法）这一族的总称 |
| JWT | **J**SON **W**eb **T**oken | RFC 7519，本项目用它做访问令牌 |
| JWKS | **J**SON **W**eb **K**ey **S**et | JWK 的集合，公钥发布格式（RFC 7517） |
| JWE | **J**SON **W**eb **E**ncryption | `RSA-OAEP` / `RSA1_5` 属于这一层，RFC 7516 |
| RS / PS / ES / HS | RSA / PSS / **ECDSA** / **HMAC** | 四个算法族前缀，本章反复出现 |

一句话：**RSA 是钥匙类型，RSASSA 是签名方案，RS256 是这套方案在 JWT 里的代号。**

---

## 2. 签名是怎么签出来的

ES256、RS256 的骨架完全一样，都是三步，只有第三步用到钥匙：

```text
消息（任意长度）
  │ 1. 哈希：SHA-256
  ▼
32 字节摘要                      ← 谁都能算
  │ 2. 编码 / 填充
  ▼
定长数据（ES256 64 字节 / RS256 256 字节）
  │ 3. 私钥运算
  ▼
签名                             ← 只有私钥持有者算得出来
```

三个关键理解：

- **哈希不提供身份**。它只把任意长度压成固定长度，谁都能算；改完消息，攻击者也能重算。
- **身份来自第三步**。没有私钥就造不出第三步的结果——"防篡改"的真正来源在这里。
- **验签是第三步的逆运算**，用公钥做，所以公钥可以公开。

RS256 的第三步，展开是这样：

```text
摘要 → 加上"这是 SHA-256"的标记 → 补成 256 字节 → RSA 私钥运算 → 256 字节签名
```

**RSA 在签名里只干一件事：把一段谁都能拼出来的 256 字节，变成一段只有私钥持有者才能拼出来的 256 字节。** 前面的哈希、填充都不含秘密。

三个容易误解的点：

1. **签名不是加密**。JWT 的 header/payload 只是 Base64url，拿到 token 的人都能解开看。签名只保证"改不了、冒充不了"，保密靠 TLS。
2. **RS256 是确定性的**。同一消息、同一密钥，每次签出来一模一样（PSS 才有随机盐），所以 JWT 必须带 `iat`/`exp`/`jti` 这类会变的声明。
3. **只有哈希不算签名**。那只是校验和，防不了恶意篡改。

---

## 3. ES256：请求签名

### 用在哪

- **客户端请求签名**：浏览器/App 用本地私钥签一个 DPoP proof（JWT），放 `DPoP` 头；
  网关验签、校验 `htm`/`htu`/`iat`/`ath`，并核对 token 的 `cnf.jkt` 与 proof 一致才放行。
- **不再有公钥登记**：客户端首次在设备上生成 P-256 密钥对，公钥以 JWK 内嵌在 proof 的 header 里，
  服务端验签时直接取用；私钥永不上传。

算法标识固定为 `ES256`（`crv=P-256`），服务端只接受这一种组合
（`DpopUtils` 遇到别的 `alg`/`crv` 直接拒绝）。

### 具体细节

| 项 | 取值 | 说明 |
| :--- | :--- | :--- |
| 曲线 | P-256 / secp256r1 / prime256v1 | JOSE 里 `crv: "P-256"` |
| 哈希 | SHA-256 | Java 侧即 `SHA256withECDSA` |
| 签名编码 | **IEEE P1363**：`r‖s` 各 32 字节，共 64 字节 | JOSE 要求的格式；**Java 默认输出 DER**，必须转一次 |
| 公钥编码 | JWK（`kty`/`crv`/`x`/`y`） | 内嵌在 proof header；服务端据此算 `jkt`（RFC 7638） |
| 传输 | Base64url | 签名头、公钥字段都是它 |

### 为什么选 ES256 而不是 RSA

1. **对齐业界标准**：RFC 9449（DPoP）的示例就是 `alg=ES256 / crv=P-256`，
   开放银行类规范（FAPI）也推荐 ES256；
2. **客户端友好**：浏览器 Web Crypto 原生支持 P-256，私钥生成快、体积小（32 字节），
   适合"留在设备上"；RSA-2048 私钥大、生成慢；
3. **签名更短**：ES256 64 字节 vs RSA-2048 的 256 字节，每个请求都带，差 4 倍；
4. **DDoS 面更小**：验签成本更低（RSA 验签也快，但签名/密钥生成差距明显）。

### 边界

- **不签请求体**：按 RFC 9449，报文完整性交给 TLS；签名只证"这个客户端持有私钥"。
- **防重放靠 `iat` 窗口 + `jti`**：每个 proof 的 `jti` 在 Redis 原子占位一次。
- **令牌绑定**：登录时把 proof 的 `jkt` 写进 token 的 `cnf`，之后每个业务请求都要带 `ath`。
- **小程序不走这套**：没有硬件密钥库，私钥只能和 token 放同一个明文 Storage，
  签名等于白做——见 [request-signing.md](request-signing.md) §7。
- **网关强制校验**：带访问令牌的请求都必须带 proof，缺失直接 401。

### 代码位置

| 位置 | 作用 |
| :--- | :--- |
| `tj-common` `DpopUtils` | proof 解析/验签、JWK 指纹 `jkt`、`ath` 计算 |
| `tj-common` `RequestSignUtils` | DER ↔ P1363 转换（验签用） |
| `tj-gateway` `DpopFilter` | 校验 proof：`htm`/`htu`/`iat`/`ath`/`cnf.jkt`、jti 防重放 |
| `tj-auth` `DpopProofService` | 登录/刷新校验 proof、jti 防重放、htu 规整 |
| `tj-auth` `JwtIssuer` | access/refresh 写 `cnf.jkt`、refresh 绑定 `jwt:dpop:{jti}` |

---

## 4. RS256：JWT 令牌

### 用在哪

- **auth 签发 JWT**：`Algorithm.RSA256(privateKey, publicKey)`；
- **网关验签 JWT**：`JwtTokenVerifier`（RS256），也支持 mp-api 的委托令牌；
- **JWKS**：`/auth/v2/jwks` 发布 `{kty:RSA, n, e, alg:RS256, use:sig}`；
- **mp-api 委托凭据**：BFF 用独立 RSA 私钥签发短期令牌，网关用对应公钥验签；
- **k8s 的签名密钥 Secret**：`generate-security-secrets.ps1` 生成 RSA-2048 的
  `gateway-signing-key` / `mp-gateway-signing-key`。

### 具体细节

| 项 | 取值 |
| :--- | :--- |
| 密钥长度 | RSA-2048 |
| 私钥格式 | PKCS#8 PEM（`BEGIN PRIVATE KEY`）——Spring/`RsaKeyLoader` 只认这个 |
| 公钥格式 | X.509 PEM（`BEGIN PUBLIC KEY`） |
| 签名算法 | RS256（PKCS#1 v1.5 + SHA-256），**不是** PSS |
| 传递方式 | `Authorization: Bearer <jwt>`；JWKS 用 n/e |

### JWK / JWKS：公钥怎么发布、怎么拿到

JWT 验签要公钥。**JWK** 是把公钥写成 JSON 的标准格式（RFC 7517），**JWKS** 是它的集合端点。

| 概念 | 是什么 | 本项目 |
| :--- | :--- | :--- |
| **JWK** | 一把密钥的 JSON 表示（公钥、私钥都能表示；发布端点只放公钥） | `{kty, use, alg, n, e, kid}` |
| **JWKS** | 一组 JWK，外层 `{"keys":[...]}` | `/auth/v2/jwks`，稳态一把，轮换窗口内两把 |

本项目返回的 JWK（`JwkController.java:39-57`，Base64url 无 padding）：

| 字段 | 值 | 含义 |
| :--- | :--- | :--- |
| `kty` | `RSA` | 钥匙类型 |
| `use` | `sig` | 只用于验签，不用于加密 |
| `alg` | `RS256` | 配套算法 |
| `n` | 256 字节的 Base64url | RSA 模数，公钥的主体 |
| `e` | `AQAB` | 公钥指数 65537（`0x010001` 的 Base64url） |
| `kid` | 公钥 DER 的 SHA-256 前 16 字节的 Base64url（无 padding） | 区分新旧密钥；JWT 头部与 JWKS 共用，轮换时按它选 key（见 [key-rotation.md](key-rotation.md) §3.5.1） |

`n` + `e` 就是完整公钥，和 PEM 里 `BEGIN PUBLIC KEY` 是同一把钥匙的两种编码。

**两种拿到公钥的方式（网关都支持）：**

| 方式 | 配置 | 轮换行为 |
| :--- | :--- | :--- |
| 拉 JWKS | `tj.auth.jwt.jwks.service-name: auth-service`（或 `uri`）+ `refresh-interval: 10m` | 每 10 分钟刷新一次，**热生效** |
| 挂 PEM 文件 | `tj.auth.jwt.public-key-path: file:/run/secrets/gateway-public-key/public_key.pem` | 文件不变就永远验旧 key，**必须重启** |

K8s 生产用的是第二种，所以换密钥要滚动重启；想热切换就把网关切到第一种。

**验签方怎么选 key：**

1. 看 JWT header 里的 `alg`（本项目固定 `RS256`）；
2. 若 JWKS 里有多把 key，按 header 的 `kid` 选对应那一把。

本项目已按 `kid` 选 key：JWT 头部与 `/jwks` 的 `kid` 都由公钥派生；配置 `previous-public-key-path`
后，JWKS 同时发布当前公钥与上一把公钥，验签按 `kid` 命中对应的一把。轮换窗口的配置、验证与下线步骤
见 [key-rotation.md](key-rotation.md)，本文不重复。

### 为什么 JWT 用 RSA 而不是 ES256

**正面理由（三条）：**

- **生态与互操作**：`java-jwt`（Auth0）的 `RSA256` 与 JWKS 的 n/e 是最成熟的组合，网关、mp-api、
  第三方调试工具（jwt.io 之类）都直接认；ES256 在 JOSE 里同样标准，但本项目没接过，等于新增依赖；
- **历史与多端一致**：现网的 token 与 JWKS 已经按 RS256 发布。换算法是**协议变更**而不是配置项：
  auth 签发、网关验签、mp-api 委托令牌、JWKS 的 `alg`、以及已签发未过期 token 的过渡期，必须一起动；
- **频率不对等**：JWT 只在登录/刷新时签一次，请求签名却是每请求一次——后者才值得为体积和速度优化。

**反面：这次选择要付的代价（RSA 在这条路径上的短板）：**

| 短板 | 在本项目里的具体表现 | 什么时候会真的痛 |
| :--- | :--- | :--- |
| 体积 | 签名 256 字节（Base64url 约 342 字符），ES256 只需 64 字节（约 86 字符）；token 整体约大 30%；JWKS 里 `n` 也是 342 字符 | 每请求都带 token 的高频接口、移动端流量、审计里存 token |
| 签发慢 | 私钥运算约 1 ms/次，ECDSA 约 0.2 ms | 每个请求都签发或需要批量签发时，耗时差异更值得关注 |
| 密钥生成慢 | 轮换、冷启动时生成一对 RSA-2048 要毫秒到秒级 | 自动化轮换、CI 里频繁生成密钥时会明显变卡 |
| 库限制 | `java-jwt 4.5.0` 只有 RS/HS/ES，**没有 PS256，也没有 EdDSA** | 想升级到 PSS 或 Ed25519 必须先换库，不是改配置 |
| ~~无 kid~~（2026-12 已修复） | JWKS 现在可同时发布新旧两把 key（带 `kid`），token 也带 `kid`；`tj.auth.jwt.previous-public-key-path` 保留旧公钥，轮换窗口内旧 token 仍可验签 | 双钥过渡期结束后记得下线旧钥，否则失去轮换意义 |
| 后量子迁移 | RSA 要更长密钥才扛得住经典攻击，迁移包袱比 EC 大 | 长期问题，不是现在 |
| TLS 侧遗留 | 叶证书已换 EC P-256，但 CA 仍是 RSA-3072 | 新建 PKI、更换信任根时 |

**把"不致命"量化一下：**

| 指标 | RSA | ES256 | 在本项目里的分量 |
| :--- | :--- | :--- | :--- |
| 签发一次 | ~1 ms | ~0.2 ms | 每次登录或刷新才签发，单次耗时差约 0.8 ms |
| **验签一次** | **~0.05 ms（更快）** | ~0.5 ms | 网关每请求验一次，**RSA 反而是优势** |
| 每 token 体积 | +192 字节（Base64url 后约 +260 字符） | — | 控制面 REST 可忽略，高频轮询才明显 |
| 密钥生成 | 毫秒~秒 | 亚毫秒 | 只在轮换时发生 |

注意验签这一行：**RSA 的"慢"是签名慢，验签反而是它最快的地方**（公钥指数固定 65537，一次小模幂就够）。
在"一次签发、千万次验签"的 JWT 路径上，这不是短板，是加分项。

**所以结论不是"RSA 更好"，而是"这次换算法，收益小于风险"：**

- 收益：token 小 30%、签发快 0.8 ms——都落在低频路径上；
- 风险：协议变更、过渡期、旧 token、mp-api 要同步——任何一处漏改就是线上 401。

两条要记住的**真实约束**（不是理论短板）：

1. **轮换窗口要留够**：`kid` 与 `previous-public-key-path` 已补上（2026-12），旧公钥要留到旧 refresh token 过期，操作见 [key-rotation.md](key-rotation.md)；
2. **库不支持 PSS/EdDSA**——想现代化必须先换 JOSE 库，见 §7。

> 所以：**请求签名用 ES256、令牌用 RS256**，两者职责不同，不要为了"统一"去改其中一个。

### 代码位置

| 位置 | 作用 |
| :--- | :--- |
| `tj-auth` `JwtIssuer` / `RsaKeyLoader` | 读 PKCS#8 私钥、签发 RS256 |
| `tj-auth` `JwkController` | 发布 `kty=RSA, alg=RS256` |
| `tj-gateway` `JwtTokenVerifier` / `JwksPublicKeyProvider` | 验签（含 mp 委托令牌） |
| `k8s/generate-security-secrets.ps1` | 生成 RSA 签名密钥对并写入 Secret |

---

## 5. 密钥：文件里有什么、放哪、怎么换

### 私钥里到底有什么

私钥 PEM 不是"一段神秘字符串"，解析后就是一张表：

| 字段 | 含义 | 出现在哪 | 谁看得到 |
| :--- | :--- | :--- | :--- |
| `n` | 模数（RSA-2048 即 2048 位） | 私钥 + 公钥 | 公开，`/jwks` 里的 `n` |
| `e` | 公钥指数，固定 `65537` | 私钥 + 公钥 | 公开，`/jwks` 里的 `e` |
| `d` | 私钥指数 | 仅私钥 | 仅 auth |
| `p`、`q` | 两个大素数（CRT 加速用） | 仅私钥 | 仅 auth |

**代码只认路径，不认这些数字**：配置里只有 `private-key-path` / `public-key-path`，不会出现 p、q、d。
Java 里对应 `java.security.interfaces.RSAPrivateCrtKey`（`getPrimeP()` / `getPrimeQ()` / `getPrivateExponent()`）。

### 文件放在哪

| 环境 | 私钥 | 公钥 | 谁加载 |
| :--- | :--- | :--- | :--- |
| 本地（IDE 跑 auth） | `docker/keys/jwt-private.pem`（`file:../docker/keys/...`） | `docker/keys/jwt-public.pem` | 启动前跑 `docker/scripts/generate-local-security.ps1`；`application-local.yaml` 需 `allow-default-key: true` |
| K8s | Secret `gateway-signing-key` 的 `private_key.pem` | 同 Secret 的 `public_key.pem` | 挂到 `/run/secrets/gateway-private-key/`，`TJ_JWT_PRIVATE_KEY` 指过去 |
| 网关（K8s） | 不持有 | 挂 `/run/secrets/gateway-public-key/public_key.pem` | `tj.auth.jwt.public-key-path` |
| mp-api | 自己的 `mp-gateway-signing-key` | 网关持有对应公钥 | `mp-gateway-signing-key` |

> 注意：`tj-auth/src/main/resources/keys/` 和 `docker/keys/` 是**两对不同的密钥**。
> IDE 跑 auth、Docker 跑网关时如果指向的不是同一对，会出现"登录成功但网关 401"。

### 密钥轮换

轮换的操作步骤（备份、生成新钥、双钥窗口、验证、回滚、窗口结束删旧钥）与命令都在 [key-rotation.md](key-rotation.md)，
本文不重复。与算法相关的结论只有一句：新钥签发、旧公钥留在 `previous-public-key-path` 过渡，至少等一个
`refresh-ttl`（默认 7 天）再下线旧公钥。

> 生效速度取决于网关怎么拿公钥：走 JWKS 的按 `tj.auth.jwks.refresh-interval`（默认 10 分钟）热刷新；
> 挂静态 PEM（`tj.auth.jwt.public-key-path`，当前 K8s 网关清单即是）的不会自动刷新，必须跟着滚动重启。

---

## 6. 明确**不用**的东西

| 项 | 状态 | 原因 |
| :--- | :--- | :--- |
| SHA3（含 `sha3Helper`） | 已清理 | 从未被调用；安全性上不比 SHA-256 强，FAPI 明确要求 ES256 |
| HS256（对称签名 JWT） | 不使用 | 密钥要分发到所有验签方，等于共享秘密 |
| 自研签名串格式 | 不使用 | 直接对齐 RFC 9449 的 proof JWT（`htm`/`htu`/`iat`/`jti`/`ath`），避免"各家实现不一致" |
| 对称加密做传输加密 | 不使用 | 传输层交给 TLS；字段级加密另有 `SensitiveFieldCrypto` |

---

## 7. 换算法的代价速查

| 你想改 | 必须同步改 | 风险 |
| :--- | :--- | :--- |
| JWT：RS256 → ES256 | auth 签发、网关验签、mp-api、JWKS 的 `alg`、已发出去的 token（需要过渡期） | **高**：协议变更，客户端要能处理新 token |
| JWT：RS256 → PS256 | 同上，另外还要换 JOSE 库 | **高**：`java-jwt 4.5.0` 不支持 PSS |
| JWT：RS256 → EdDSA | 同上，且要换库 + 客户端全支持 Ed25519 | **高**：浏览器兼容性不齐 |
| 请求签名：ES256 → 其它 | 四端客户端（Web/Admin/小程序不参与）、网关验签、proof 内嵌公钥的校验 | **高**：客户端要重新生成密钥，旧 token 的 `cnf.jkt` 不再匹配 |
| TLS 叶证书：EC → RSA | 证书生成脚本；服务端配置不变 | **低**：只需重新签发、重启 |
| TLS CA：RSA → EC | 整套 PKI 重建，所有服务与中间件重新签发 | **高**：等于信任根轮换 |

---

## 8. 一句话记住

- **ES256**：证"这个请求是某个客户端发的"——请求签名。
- **RS256**：证"这个令牌是 auth 签的"——JWT 与 JWKS。
- **TLS 证书**：证"这个连接对面是谁"——HTTPS（入口 TLS 当前默认关闭，见 [入口 TLS](../deployment/ingress-tls.md)）。
- **名字**：RSA 是钥匙类型，RSASSA 是签名方案，RS256 是 JWT 里的代码代称。

三层各管一段，换之前先确认自己在动哪一层。
