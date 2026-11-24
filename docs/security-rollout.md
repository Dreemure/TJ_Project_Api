# 内部链路加密：落地方案与进度

> 本文记录 Kubernetes 内部 TLS 验收步骤和早期实验。
> 风险分析与威胁模型见 [`internal-tls.md`](internal-tls.md)；
> PKI 证书的运维（生成 / 轮换 / 生产注意事项）见 [`../docker/tls/README.md`](../docker/tls/README.md)。

---

## 0. 一句话结论

**要做的是传输层加密（TLS → mTLS），不是请求签名。**
签名解决"不可否认、跨信任域"，而本项目缺的是"内网这几跳根本没有加密与身份"。
理由与行业对照见 [`internal-tls.md`](internal-tls.md) 与下面 §5。

---

## 1. 要覆盖的链路

下面记录改造前的链路和改造目标。Kubernetes 入口可由 Ingress 终止 HTTPS。

| 链路 | 现状 | 本方案 |
| :--- | :--- | :--- |
| 外部 → 网关 | HTTPS | 不变 |
| 网关 → 业务服务 HTTP | **明文** | TLS |
| 服务 ↔ 服务 gRPC | **明文**，`user-info` 是明文 JSON 且服务端零校验 | **mTLS** |
| 网关 → auth `/jwks` | 已修（网关默认用本地公钥，明文拉取默认拒绝） | 不变 |

**gRPC 那条是重点**：它是身份伪造的直接入口 —— 谁能连上 `1101x` 就能自称任意用户。
单向 TLS 只加密、不认身份，所以 gRPC 这条**必须走到 mTLS** 才算真的修好。

---

## 2. 验证记录

### 改造期间的记录

| 项 | 状态 |
| :--- | :--- |
| PKI 生成脚本 + 自检 | ✅ 已完成并验证（14 张证书，链/SAN/EKU/PKCS#8 全部通过） |
| `docker/tls/` 加入 `.gitignore` | ✅ 已验证私钥不会入库 |
| Nacos 配置就位（bundle + gRPC TLS 开关） | ✅ 已完成，**默认关闭**（`TJ_TLS_ENABLED=false`） |
| **自动探测：证书齐自动加密、缺证书自动明文** | ✅ 已实现并有端到端测试（`InternalTlsEnvironmentPostProcessor` + `InternalTlsHttpsIntegrationTest`） |
| **证书链能否支撑 mTLS 握手** | ✅ **已在容器内实测通过**（见本节） |
| **网关 `lb://` → https 的写法** | ✅ **已实测解决**（见 §4.1） |
| 业务端口收敛 | 当前由 Kubernetes Service 实现（见 §3） |
| **Nacos 实例是否携带 https scheme** | 早期实验未覆盖，当前部署使用 Kubernetes Service DNS（见 §4.1） |

### mTLS 证书链实测结论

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
> **Spring Boot 侧的落地已由自动化测试覆盖**：`tj-common` 的 `InternalTlsHttpsIntegrationTest`
> 用 keytool 现场签发证书起真实 Tomcat，断言 `server.ssl` 真的把端口切到了 HTTPS；
> `tj-gateway` 的 `UpstreamTlsConfigTest` 断言同一套 PEM 能被 Netty 解析成下游客户端上下文。


### 当前 Kubernetes 验收

默认部署由 Secret 启用业务服务的 TLS、gRPC mTLS 和 CRL 检查。网关通过业务 Service DNS 建立下游 HTTPS 连接，并出示客户端证书。Ingress 可终止公网 TLS，业务 Pod 健康探针使用独立管理端口。先按部署手册启动应用，再用单独的终端转发 auth 的 gRPC 端口。[Kubernetes 部署手册](kubernetes-deployment.md)

~~~powershell
kubectl -n tj port-forward svc/auth-service 11011:11011
~~~

在 API 仓库根目录探测握手。第一条预期被服务端拒绝，第二条预期通过证书验证。

~~~powershell
openssl s_client -connect localhost:11011 -servername auth-service -verify_hostname auth-service -verify_return_error -alpn h2 -CAfile docker/tls/internal-ca.crt -brief
openssl s_client -connect localhost:11011 -servername auth-service -verify_hostname auth-service -verify_return_error -alpn h2 -CAfile docker/tls/internal-ca.crt -cert docker/tls/gateway-service.crt -key docker/tls/gateway-service.key -brief
~~~

再经网关验证业务接口。握手验证覆盖客户端证书和服务器身份，业务接口验证覆盖路由及应用的身份授权。

---

## 3. 入口和业务端口

业务 HTTP 与 gRPC 通过集群内 Service 访问。开发时可用 `kubectl -n tj port-forward` 临时访问指定 Service。公开流量使用可选 Ingress 的网关和站点路由，管理界面使用端口转发。

---

## 4. 早期网关实验

本节保留迁移前 Spring Cloud Gateway 实验结果。当前 Kubernetes 的下游 TLS 使用 Service DNS。早期实验未验证 Nacos 上报的实例 scheme。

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


### 4.2 Pod 内证书路径

每个服务通过 `tj-tls-<service>` Secret 把自身证书、私钥、内部 CA 和 CRL 挂载在 `/app/keys`。部署对照 [安全加固落地说明](security-hardening.md)。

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

- [x] 用 OpenSSL 验证不带证书时握手被拒绝、携带证书时握手成功。
      （2026-11 实测：`openssl s_client` 不带客户端证书 → `alert certificate required`，alert 116）
- [x] 网关访问业务接口成功，业务 Pod 的就绪探针通过。
      （2026-11 实测：经网关 `https://127.0.0.1:10010` 调用 user / auth 均到达业务层；
      k8s 探针走独立管理端口，不受 TLS 影响）
- [ ] 业务 Service 保持集群内访问，管理端口通过临时端口转发使用。
