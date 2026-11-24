# 密码学算法清单：ES256 与 RSA 分别用在哪

> 项目里**不是"一种算法走到底"**：应用层签名用 **ES256（ECDSA P-256 + SHA-256）**，
> 令牌用 **RSA（RS256）**，传输层证书又是另一套（叶证书 EC P-256、CA RSA-3072）。
> 这份文档把三处分开写清楚——**换算法时要知道自己在动哪一层**。
>
> 相关文档：[请求签名协议](request-signing.md) · [内部链路 TLS](internal-tls.md) · [数据面加密](data-plane-tls.md)

---

## 0. 一页总览

| 用途 | 算法 | 参数 | 密钥/签名长度 | 用在哪 |
| :--- | :--- | :--- | :--- | :--- |
| **请求签名**（客户端 → 网关） | **ES256** = ECDSA + SHA-256 | 曲线 P-256（secp256r1），签名编码 IEEE P1363（r‖s） | 签名 64 字节；公钥 SPKI | `X-Tj-Signature` 头；用户签名密钥注册 |
| **JWT 令牌**（auth 签发） | **RS256** = RSASSA-PKCS1-v1_5 + SHA-256 | RSA-2048；私钥 PKCS#8，公钥 X.509 | 签名 256 字节 | 登录 token、刷新 token、mp-api 委托凭据 |
| **JWKS 公钥发布** | RSA | `kty=RSA, alg=RS256, use=sig` | n/e | `/auth/v2/jwks` |
| **内部 TLS CA** | RSA | RSA-3072，10 年 | — | `internal-ca.crt` |
| **服务叶证书** | ECDSA | P-256，90~365 天 | — | 各服务 HTTPS / gRPC / mTLS |
| **Elasticsearch 证书** | RSA | RSA-2048 | — | ES 的 HTTP / transport TLS |

一句话：**ES256 用于"证明请求是谁发的"，RSA 用于"签发令牌"和"签发证书"。**

---

## 1. ES256（ECDSA P-256 + SHA-256）

### 用在哪

- **客户端请求签名**：浏览器/App 用本地私钥签「规范字符串」，放 `X-Tj-Signature` 头；
  网关验签通过才继续。
- **签名密钥注册**：客户端首次启动时在设备上生成 P-256 密钥对，**只把公钥**（SPKI，Base64url）
  注册给 auth 服务；服务端只存公钥、只能验签，拿不到私钥。

算法标识固定为 `ES256`，注册接口收到别的算法会直接拒绝
（`SIGN_ALGORITHM_UNSUPPORTED`，auth 侧只有这一个取值）。

### 具体细节

| 项 | 取值 | 说明 |
| :--- | :--- | :--- |
| 曲线 | P-256 / secp256r1 / prime256v1 | JOSE 里 `crv: "P-256"` |
| 哈希 | SHA-256 | Java 侧即 `SHA256withECDSA` |
| 签名编码 | **IEEE P1363**：`r‖s` 各 32 字节，共 64 字节 | JOSE 要求的格式；**Java 默认输出 DER**，必须转一次 |
| 公钥编码 | SPKI（X.509 SubjectPublicKeyInfo）Base64url | 自带曲线标识，避免"裸坐标点"歧义 |
| 传输 | Base64url | 签名头、公钥字段都是它 |

### 为什么请求签名选 ES256 而不是 RSA

1. **对齐业界标准**：RFC 9449（DPoP）的示例就是 `alg=ES256 / crv=P-256`，
   开放银行类规范（FAPI）也推荐 ES256；
2. **客户端友好**：浏览器 Web Crypto 原生支持 P-256，私钥生成快、体积小（32 字节），
   适合"留在设备上"；RSA-2048 私钥大、生成慢；
3. **签名更短**：ES256 64 字节 vs RSA-2048 的 256 字节，每个请求都带，差 4 倍；
4. **DDoS 面更小**：验签成本更低（RSA 验签也快，但签名/密钥生成差距明显）。

### 边界

- **不签请求体**：按 RFC 9449，报文完整性交给 TLS；签名只证"这个客户端持有私钥"。
- **不防重放靠签名本身**：靠时间戳窗口 + nonce（Redis 原子占位）。
- **小程序不走这套**：没有硬件密钥库，私钥只能和 token 放同一个明文 Storage，
  签名等于白做——见 [request-signing.md](request-signing.md) §7。
- **该能力默认关闭**（`tj.sign.enabled=false`），逐步启用。

### 代码位置

| 位置 | 作用 |
| :--- | :--- |
| `tj-common` `RequestSignUtils` | 规范字符串、`SHA256withECDSA`、DER ↔ P1363 转换 |
| `tj-gateway` `RequestSignFilter` / `SignKeyResolver` | 验签、按用户取公钥（Redis 缓存） |
| `tj-auth` `SignKeyController` / `UserSignKeyServiceImpl` | 公钥注册、算法只接受 `ES256` |
| `tj-auth` `UserSignKey.algorithm` | 数据库里固定存 `ES256` |

---

## 2. RSA（RS256 = RSASSA-PKCS1-v1_5 + SHA-256）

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

### 为什么 JWT 用 RSA 而不是 ES256

- **生态与互操作**：`java-jwt`（Auth0）的 `RSA256` 与 JWKS 的 n/e 是最成熟的组合，
  网关、mp-api、第三方调试工具都直接认；
- **历史与多端一致**：现网的 token 与 JWKS 已经按 RS256 发布，换算法是**协议变更**
  （客户端、网关、mp-api、JWKS 都要同时改），不是配置项；
- **RSA 的短板在这里不致命**：JWT 不是每请求都签一次，签发/验签频率远低于请求签名。

> 所以：**请求签名用 ES256、令牌用 RS256**，两者职责不同，不要为了"统一"去改其中一个。

### 代码位置

| 位置 | 作用 |
| :--- | :--- |
| `tj-auth` `JwtIssuer` / `RsaKeyLoader` | 读 PKCS#8 私钥、签发 RS256 |
| `tj-auth` `JwkController` | 发布 `kty=RSA, alg=RS256` |
| `tj-gateway` `JwtTokenVerifier` / `JwksPublicKeyProvider` | 验签（含 mp 委托令牌） |
| `k8s/generate-security-secrets.ps1` | 生成 RSA 签名密钥对并写入 Secret |

---

## 3. 传输层证书的算法（别和应用层签名混在一起）

| 证书 | 算法 | 有效期 | 生成脚本 |
| :--- | :--- | :--- | :--- |
| 内部 CA | RSA-3072 | 10 年 | `gen-internal-pki.ps1` |
| 14 个业务服务 + 网关 | ECDSA P-256 | 90 天（`-Days` 可调） | 同上 |
| Redis / RabbitMQ | ECDSA P-256 | 同叶证书 | 同上 |
| Elasticsearch | **RSA-2048** | 同叶证书 | 同上（ES 对 EC 支持不够稳妥，显式用 RSA） |
| MySQL | RSA（服务端自动生成） | 由 MySQL 管理 | `mysql:8.4` 镜像 |

**为什么叶证书用 EC**：TLS 握手每次都发生，ECDSA 签名/验签更快、证书更小；
**为什么 CA 用 RSA**：兼容性最好，且 CA 只在签发时用一次，性能不重要。

统一要求：私钥必须是 **PKCS#8**；SAN 必须包含客户端实际连接的主机名；EKU 按角色
（服务端 `serverAuth`，双向认证再加 `clientAuth`）。

---

## 4. 明确**不用**的东西

| 项 | 状态 | 原因 |
| :--- | :--- | :--- |
| SHA3（含 `sha3Helper`） | 已清理 | 从未被调用；安全性上不比 SHA-256 强，FAPI 明确要求 ES256 |
| HS256（对称签名 JWT） | 不使用 | 密钥要分发到所有验签方，等于共享秘密 |
| 自研签名串格式 | 不使用 | 直接对齐 RFC 9449 的规范字符串，避免"各家实现不一致" |
| 对称加密做传输加密 | 不使用 | 传输层交给 TLS；字段级加密另有 `SensitiveFieldCrypto` |

---

## 5. 换算法的代价速查

| 你想改 | 必须同步改 | 风险 |
| :--- | :--- | :--- |
| JWT：RS256 → ES256 | auth 签发、网关验签、mp-api、JWKS 的 `alg`、已发出去的 token（需要过渡期） | **高**：协议变更，客户端要能处理新 token |
| 请求签名：ES256 → 其它 | 四端客户端（Web/Admin/小程序不参与）、网关验签、公钥注册接口 | **高**：客户端要重新生成并注册密钥 |
| TLS 叶证书：EC → RSA | 证书生成脚本；服务端配置不变 | **低**：只需重新签发、重启 |
| TLS CA：RSA → EC | 整套 PKI 重建，所有服务与中间件重新签发 | **高**：等于信任根轮换 |

---

## 6. 一句话记住

- **ES256（ECDSA P-256 + SHA-256）**：证"这个请求是某个客户端发的"——请求签名。
- **RSA（RS256）**：证"这个令牌是 auth 签的"——JWT 与 JWKS。
- **EC P-256 / RSA-3072**：证"这个连接对面是谁"——TLS 与 mTLS。

三层各管一段，换之前先确认自己在动哪一层。
