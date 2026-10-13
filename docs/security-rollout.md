# 内部链路加密：落地方案与进度

> 本文是**执行文档**：分阶段、每阶段有验证方法与回滚方式。
> 风险分析与威胁模型见 [`internal-tls.md`](internal-tls.md)；
> PKI 证书的运维（生成 / 轮换 / 生产注意事项）见 [`../docker/tls/README.md`](../docker/tls/README.md)。

---

## 0. 一句话结论

**要做的是传输层加密（TLS → mTLS），不是请求签名。**
签名解决"不可否认、跨信任域"，而本项目缺的是"内网这几跳根本没有加密与身份"。
理由与行业对照见 [`internal-tls.md`](internal-tls.md) 与下面 §5。

---

## 1. 要覆盖的链路

HTTPS 只保护到 TLS 终止点（Nginx Proxy Manager）。终止点之后全是明文：

| 链路 | 现状 | 本方案 |
| :--- | :--- | :--- |
| 外部 → 网关 | HTTPS | 不变 |
| 网关 → 业务服务 HTTP | **明文** | TLS |
| 服务 ↔ 服务 gRPC | **明文**，`user-info` 是明文 JSON 且服务端零校验 | **mTLS** |
| 网关 → auth `/jwks` | 已修（网关默认用本地公钥，明文拉取默认拒绝） | 不变 |

**gRPC 那条是重点**：它是身份伪造的直接入口 —— 谁能连上 `1101x` 就能自称任意用户。
单向 TLS 只加密、不认身份，所以 gRPC 这条**必须走到 mTLS** 才算真的修好。

---

## 2. 分阶段落地（每阶段独立可回滚）

### 阶段 0：完成状态

| 项 | 状态 |
| :--- | :--- |
| PKI 生成脚本 + 自检 | ✅ 已完成并验证（14 张证书，链/SAN/EKU/PKCS#8 全部通过） |
| `docker/tls/` 加入 `.gitignore` | ✅ 已验证私钥不会入库 |
| Nacos 配置就位（bundle + gRPC TLS 开关） | ✅ 已完成，**默认关闭**（`TJ_TLS_ENABLED=false`） |
| **证书链能否支撑 mTLS 握手** | ✅ **已在容器内实测通过**（见 §0.1） |
| **网关 `lb://` → https 的写法** | ✅ **已实测解决**（见 §4.1） |
| 端口收敛覆盖文件 | ✅ 已完成并验证（见 §3） |
| **Nacos 实例是否携带 https scheme** | ⏳ 待验证（见 §4.1 结论三，唯一剩余未决项） |

### 0.1 mTLS 证书链实测结论

在 `eclipse-temurin:25-jre` 容器里用 `openssl s_server -Verify 1`（强制客户端证书）
+ `s_client` 做了正反两项断言，**两项都通过**：

| 断言 | 结果 | 证据 |
| :--- | :--- | :--- |
| ① 不带客户端证书 → 必须被拒 | ✅ 通过 | `tlsv13 alert certificate required`（SSL alert 116） |
| ② 带客户端证书 → 必须成功 | ✅ 通过 | `Verify return code: 0 (ok)` |
| 附带：14 张证书逐张过 CA 验签 | ✅ 通过 | 14 通过 / 0 失败 |

**只做断言②是没有意义的** —— 单向 TLS 也能过。断言①才是"mTLS 真的在强制"的证据。

另外做了个交叉验证（用一个服务的证书冒充另一个）：**任意由内部 CA 签发的证书都能通过链校验**。
这说明：

- 「链校验」只回答"是不是我们签的"，**不回答"是哪个服务"**；
- 要区分身份必须读证书里的 **CN/SAN** —— 这正是 mTLS 授权策略的基础，
  也是"每个服务单独一张证书"的意义所在（共用一张就失去了区分能力）。

> ⚠️ 本次验证的是**证书链与 EKU 配置**，不是"Spring Boot 配好了没有"。
> 证书链的有效性与 HTTP 客户端实现无关 —— openssl 能证明链可用、EKU 正确、
> 双向认证生效，Spring Boot 用的是同一套证书。
> **Spring Boot 侧的落地（`TJ_TLS_ENABLED=true` 后能否正常启动）仍需本地起服务确认。**

### 阶段 1：gRPC 单向 TLS（先加密）

**为什么先做 gRPC**：它风险最高，而且**不依赖网关**（服务之间直连），
是整条链路上最容易独立验证的一环。

```powershell
# 1) 生成证书（若还没生成）
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/gen-internal-pki.ps1

# 2) 起服务时打开 TLS。证书目录按各服务实例的实际位置给
$env:TJ_TLS_ENABLED = 'true'
$env:TJ_TLS_CERT = 'file:E:/Web_Project/tjxt/TJ_Project_Api/docker/tls/auth-service.crt'
$env:TJ_TLS_KEY  = 'file:E:/Web_Project/tjxt/TJ_Project_Api/docker/tls/auth-service.key'
$env:TJ_TLS_CA   = 'file:E:/Web_Project/tjxt/TJ_Project_Api/docker/tls/internal-ca.crt'
```

**验证**（重点看有没有真的加密）：

```powershell
# 用 openssl 当客户端探一下 gRPC 端口，能完成 TLS 握手就说明服务端开了
openssl s_client -connect 127.0.0.1:11011 -CAfile docker/tls/internal-ca.crt -brief
#   期望：Verification: OK / Protocol: TLSv1.3
```

**回滚**：`TJ_TLS_ENABLED=false` 重启即可。**证书不用删**。

> ⚠️ 这一步必须先让**全部**服务都开起来再去阶段 2。因为只要有一个服务还是明文，
> 阶段 2 打开 `client-auth` 之后它就会调不通。

### 阶段 2：gRPC mTLS（过渡档 → 强制档）

```powershell
# 2a) 过渡档：收证书，但放行没带证书的调用 —— 用来确认"是不是所有服务都带上证书了"
$env:TJ_TLS_CLIENT_AUTH = 'optional'
```

观察日志确认**没有任何**"对端未提供证书"的告警后再切：

```powershell
# 2b) 强制档
$env:TJ_TLS_CLIENT_AUTH = 'require'
```

**为什么要 `optional` 过渡**：直接从 `none` 跳到 `require`，任何一个漏配的服务立刻调不通，
而报错是"对端未提供证书"这种**不告诉你是哪个服务**的信息。`optional` 档让你先看见问题、
再收紧，而不是把风险和排障成本一起压到切换那一刻。

**验证**：

```powershell
# 不带客户端证书去连 —— 在 require 档下应当被拒
openssl s_client -connect 127.0.0.1:11011 -CAfile docker/tls/internal-ca.crt -brief
#   期望：握手失败（alert certificate required / handshake failure）

# 带上客户端证书 —— 应当成功
openssl s_client -connect 127.0.0.1:11011 -CAfile docker/tls/internal-ca.crt `
  -cert docker/tls/gateway-service.crt -key docker/tls/gateway-service.key -brief
#   期望：Verification: OK
```

这两条正反验证是阶段 2 的**真正验收标准** —— 只看到"服务能起来"不算数，
必须证明"没证书进不来、有证书进得来"。

### 阶段 3：HTTP 单向 TLS（网关 → 业务服务）

在 `shared-spring.yaml` 增加 servlet 侧开关（目前**刻意没加**，见 §4.1）：

```yaml
server:
  ssl:
    enabled: ${TJ_TLS_ENABLED:false}
    bundle: internal
```

**⚠️ 前置条件**：打开之后各服务的 HTTP 端口变成 HTTPS，于是

- 网关的 `lb://` 路由必须也跟着走 https（**§4.1 的唯一未决项**）；
- **compose 里的健康检查会全部失效** —— 它们是 `cat < /dev/null > /dev/tcp/127.0.0.1/<port>`，
  这种裸 TCP 探测在 HTTPS 端口上仍能连通所以不会误报，但换成 `curl -f http://` 的写法就会失败；
- `server.port` 的直连调试要用 `https://`。

所以阶段 3 必须与 §4.1 一起做。

### 阶段 4：HTTP mTLS

`server.ssl.client-auth: need`，同样按 `none → want → need` 推进。
**收益有限**：网关到服务这条链路上，mTLS 主要防"绕过网关直连服务"，
而那件事用**端口收敛**（§3）解决得更彻底、且零代码。

---

## 3. 端口收敛：比 mTLS 更彻底、更便宜

现状：`docker-compose.yaml` 把 14 个业务服务的 HTTP 端口全部 publish 到宿主机。
只要有任一途径能连上 `1001x`，攻击者就能伪造 `user-info` —— **mTLS 之前，这是最大的洞**。

**但直接删掉端口映射会破坏"服务在宿主机跑"的开发流程**（IDE 里启动需要这些端口）。
所以不采用"直接删"，而是**加一个覆盖文件**：

```bash
# 日常开发（默认，端口可用）
docker compose up -d

# 类生产（业务服务只在 tj-spring 网络内可达）
docker compose -f docker-compose.yaml -f docker-compose.secure.yaml up -d
```

覆盖文件是 [`docker/docker-compose.secure.yaml`](../docker/docker-compose.secure.yaml)。

> ⚠️ **必须写 `ports: !reset []`，不能写 `ports: []`。**
> Compose 合并多文件时 `ports` 的规则是**追加**（[合并规则](https://docs.docker.com/compose/how-tos/multiple-compose-files/merge/)）：
> `ports: []` 只是"不追加任何东西"，基文件里的映射**原样保留** ——
> 端口依然开着，而你以为已经收敛了。`!reset []` 才是规范提供的"清除该属性"语法。
>
> 已经用 `docker compose config` 实测确认：14 个业务服务合并后**没有任何 published 端口**，
> 网关保留 `10010`，基础设施（MySQL/Redis/Nacos 等）不受影响。
> 命令见覆盖文件末尾的注释 —— **改完请自己再跑一遍**，不要相信记忆。

**这是本方案里投入产出比最高的一步：零代码、可回滚、直接消灭身份伪造的入口。**

---

## 4. 未决项（动手前必须实测，不要照抄文档）

### 4.1 网关 `lb://` → https：**已实测解决** ✅

这一条是内部 TLS 里唯一绕不过去的一环（业务服务之间走 gRPC，只有网关走 HTTP 负载均衡）。
`internal-tls.md` 早期建议把路由 uri 改成 `lbs://服务名` 并注明"请先本地验证一次"。

**我用与本项目完全相同的版本（Spring Boot 4.1.1 + Spring Cloud 2025.1.3）做了最小网关实验，
让下游的明文口与 TLS 口分别报告"谁收到了请求"，结论如下（全部实测，非推断）：**

#### 结论一：协议由**服务实例自身的 URI** 决定，与路由写法无关

| 实验 | 实例 URI | 结果 |
| :--- | :--- | :--- |
| A | `http://127.0.0.1:8081` + `http://127.0.0.1:8443`（两个都是 http） | 8 次请求 **4/4 轮询**两个口 —— 说明 `lb://` 只做负载均衡，本身不"选协议" |
| B | `https://127.0.0.1:8443` | 网关连到 **8443**，报 `SSLHandshakeException: PKIX path building failed` —— 说明它**确实换成了 HTTPS** |

**实验 B 的报错恰恰是好消息**：它证明协议已经切到 HTTPS，只是还不信任我们的内部 CA。

所以：

- **`lb://服务名` 这个写法不用改**（`lbs://` 不是真实存在的 scheme，扫描 61 个 spring-cloud jar 零命中）；
- **要改的是服务实例注册时带的 scheme**：让业务服务在 Nacos 里注册为 `https://`。

#### 结论二：`-Djavax.net.ssl.trustStore` 对网关**无效**

配了 `-Djavax.net.ssl.trustStore=/tls/ca.p12` 之后**仍然**报
`PKIX path building failed: unable to find valid certification path`。

原因：网关的上游调用走 **Reactor Netty**，它有独立的 SSL 配置，**不读那个 JVM 系统属性**。
这个坑很误导 —— 报错发生在 Netty 的 `SslHandler` 里，看起来像"证书配错了"，
实际是"你的 truststore 根本没被读到"。

**正确做法**：显式构造一个信任内部 CA 的 Netty `HttpClient`，
通过 `WebClient.Builder` 交给网关的上游过滤器：

```java
@Configuration
@ConditionalOnProperty(name = "gw.upstream-tls.enabled", havingValue = "true")
public class UpstreamTlsConfig {

    @Bean
    public HttpClient upstreamHttpClient(
            @Value("${gw.upstream-tls.ca}") Resource ca,
            // ⚠️ 用 Optional 而不是空串默认值：@Value 把空串注入 Resource 会得到 null，
            //    直接 .exists() 就是启动期 NPE（实测踩过）
            @Value("${gw.upstream-tls.client-cert:#{null}}") Optional<Resource> cert,
            @Value("${gw.upstream-tls.client-key:#{null}}") Optional<Resource> key) throws Exception {

        SslContextBuilder ssl = SslContextBuilder.forClient().trustManager(ca.getInputStream());
        if (cert.isPresent() && key.isPresent()) {
            // 出示客户端证书 → 业务服务才能校验"对面确实是网关"（mTLS）
            ssl.keyManager(cert.get().getInputStream(), key.get().getInputStream());
        }
        // 注意类型是 Netty 的 io.netty.handler.ssl.SslContext，不是 javax.net.ssl.SSLContext
        var built = ssl.build();
        return HttpClient.create().secure(spec -> spec.sslContext(built));
    }

    @Bean
    public WebClient.Builder webClientBuilder(HttpClient upstreamHttpClient) {
        // 覆盖容器里的 WebClient.Builder == 覆盖网关的出站行为
        return WebClient.builder().clientConnector(new ReactorClientHttpConnector(upstreamHttpClient));
    }
}
```

配上之后**实测通过**：

```yaml
# 启动参数
--spring.cloud.discovery.client.simple.instances.<svc>[0].uri=https://<host>:<port>
--gw.upstream-tls.enabled=true
--gw.upstream-tls.ca=file:/tls/internal-ca.crt
```

```
HTTP 200
BODY: downstream=TLS_HTTPS_8443          ← 网关经 HTTPS 连上后端，TLS 握手成功
```

#### 结论三：落地到 Nacos 时要验证的一件事

上面的实验用 `SimpleDiscoveryClient` 通过配置声明实例 URI，所以 scheme 可控。
**但 Nacos 的服务实例走的是心跳注册，未必携带 scheme** —— 需要确认：

- 各服务的 `spring.cloud.nacos.discovery.*` 能否声明 https；
- 若 Nacos 实例不带 scheme，`lb://` 会退回 http，此时需要用
  LoadBalancer 的 scheme hint（`spring.cloud.loadbalancer.clients.<svc>.hint=https`）补上。

**这一条必须在真实 Nacos 环境验证**，不能照搬上面的结论 ——
实验证明的是"网关侧的行为"，不是"Nacos 注册的内容"。

### 4.2 证书路径在两种拓扑下的差异

| 拓扑 | 证书应放的位置 | `TJ_TLS_CERT` 取值 |
| :--- | :--- | :--- |
| 服务在宿主机 | 仓库外的固定目录 | `file:E:/Web_Project/tjxt/TJ_Project_Api/docker/tls/<svc>.crt` |
| 服务在容器 | 容器内挂载点 | `file:/app/keys/<svc>.crt` |

默认值写的是 `file:./keys/${spring.application.name}.crt`，
即"在服务的工作目录下有一个 `keys/` 目录"。两种拓扑都不匹配，
所以**必须显式给环境变量**，或者自己把 `docker/tls` 映射成 `keys`。

---

## 5. 关于"要不要上请求签名"

> ## ⚠️ 本节结论**已被修订**（后加，勿只读旧结论）
>
> 下面的分析针对的是**服务间调用**，结论"不做"**在那一范围内依然成立** ——
> 服务之间的机密性与服务身份由 **mTLS** 覆盖，签名确实只是重复投入。
>
> 但后来为**另一类调用方**加了签名：**浏览器（用户端 / 管理端）→ 网关**。
> 原因与上面完全无关：
> - 浏览器**无法使用客户端证书**（客户端证书由浏览器托管，网站没有任何标准 API
>   能替用户登记证书，也不能在 `fetch` 里指定）—— 所以 mTLS 这条路对浏览器根本不成立；
> - 于是"请求确实来自某个已登记的客户端"只能靠**应用层非对称签名**来补，
>   这正是 [RFC 9449（DPoP）](https://www.rfc-editor.org/rfc/rfc9449.html) 的适用场景。
>
> 实现与协议见 [`request-signing.md`](request-signing.md)（ES256 + P1363，
> **按 RFC 9449 不签请求体**，报文完整性交给 TLS）。
> 网关开关 `tj.sign.enabled` **默认 false**，属渐进启用。
>
> 所以现在的分工是：**服务间用 mTLS，浏览器用签名，小程序两者都不用**
> （小程序既没有客户端证书能力，也没有硬件密钥库 —— 见
> [`TJ_Project_Mp/docs/miniprogram-security.md`](../../TJ_Project_Mp/docs/miniprogram-security.md)）。

原结论（针对**服务间调用**，仍然有效）：

| 签名能给的 | 服务间调用是否需要 |
| :--- | :--- |
| 真实性 / 完整性 | TLS 已经给了（传输层），签名是重复投入 |
| 不可否认（向第三方举证） | 本项目没有这种纠纷场景 |
| 防重放 | 需要额外做 crypto nonce + Redis，等真有需求再说 |
| 跨信任域调用（合作方） | 目前没有外部调用方接入 |

**对服务间而言真正缺的是机密性 + 服务身份**，那两样都是 TLS/mTLS 的职责。

**做签名时的选型**（已按此实现）：**ES256**（ECDSA P-256 + SHA-256），
**不要自研签名串格式**（本项目直接对齐 RFC 9449 的规范字符串）。
**不要用 SHA3** —— 安全性上不比 SHA-256 强，而开放银行等监管标准（FAPI）明确要求 ES256，
选 SHA3 只会带来对接麻烦。详见 [`internal-tls.md`](internal-tls.md) §6。

---

## 6. 检查清单

阶段 0（已完成）：

- [x] PKI 脚本可重复执行且自检通过
- [x] 私钥不入库（`git check-ignore` 验证）
- [x] Nacos 配置就位且**默认关闭**（不影响现有启动）

阶段 1 前：

- [ ] 确认 `openssl` 可用（脚本会自动找 Git for Windows 自带的那个）
- [ ] 决定证书目录在两种拓扑下的位置（§4.2）
- [ ] 先只给**一个**服务开 gRPC TLS，验证通过再铺开

阶段 2 验收（必须正反都验）：

- [ ] 不带客户端证书连不上
- [ ] 带客户端证书能连上
- [ ] 所有服务的日志里没有"对端未提供证书"

阶段 3 前：

- [ ] §4.1 的网关写法已**实测**出结论
- [ ] compose 健康检查已同步调整

收尾：

- [ ] 端口收敛覆盖文件到位并验证（§3）
- [ ] 轮换演练一次（`-Force` 重签 + 滚动重启）
- [ ] 到期告警已配置（30/14/7/1 天）
