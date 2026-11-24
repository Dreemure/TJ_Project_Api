# 微服务之间怎么实现 mTLS（落地版）

> 这份文档回答一个问题：**两个服务之间，代码和配置各自要做什么，才算真的 mTLS。**
>
> 不讲概念（概念见 [`service-mesh.md`](service-mesh.md) 第 1 节），只讲接线。
> 例子以 Spring Boot 4 + Java 为主，但四个旋钮的逻辑对任何语言/框架都一样。

---

## 0. 先定三件事

| 问题 | 决定什么 |
| :--- | :--- |
| 谁做服务端、谁做客户端 | 谁需要 cert+key，谁需要 truststore |
| 要不要「验身份」 | 服务端 `client-auth`：`none` / `want` / `need` |
| 证书怎么到机器上 | 文件挂载、Secret、KMS；**不要进镜像** |

一个最小闭环需要：

- 一套私有 CA（所有服务信任它）；
- 每个服务一张证书（含 **SAN**，名字 = 客户端实际连接的主机名）；
- 服务端：cert + key + CA，`client-auth` 打开；
- 客户端：CA + （需要身份时）自己的 cert + key。

---

## 1. 服务端：开 TLS + 要求客户端证书

### 1.1 Spring Boot（HTTP）

```yaml
server:
  ssl:
    enabled: true
    bundle: internal        # 见 1.2 的 bundle 定义
    client-auth: want       # none / want / need
spring:
  ssl:
    bundle:
      pem:
        internal:
          keystore:
            certificate: file:/app/keys/svc-name.crt
            private-key: file:/app/keys/svc-name.key   # 必须是 PKCS#8
          truststore:
            certificate: file:/app/keys/internal-ca.crt
```

- `client-auth: need`：没证书直接握手失败（`alert certificate required`）；
- `client-auth: want`：没证书也握手成功，**必须再叠一层应用授权**（见第 4 节）；
- 私钥是 SEC1（`BEGIN EC PRIVATE KEY`）会启动失败，先 `openssl pkcs8 -topk8 -nocrypt` 转一次。

### 1.2 管理端口不要加密

探针通常走 HTTP 管理端口，加密会让 kubelet 直接失败：

```yaml
management:
  server:
    port: 9001
    ssl:
      enabled: false     # 健康检查走明文，只在内网/本机
```

### 1.3 gRPC 服务端

```yaml
spring:
  grpc:
    server:
      ssl:
        enabled: true
        bundle: internal
        client-auth: require   # gRPC 侧建议直接 require
```

---

## 2. 客户端：信任谁 + 我是谁

### 2.1 通用原则

1. **不要关主机名校验**（`InsecureSkipVerify` / `VERIFY_NONE` / 自定义 `TrustManager` 信任一切）；
2. truststore 里**只放内部 CA**，不要混入系统默认信任库；
3. 需要出示身份时，把 cert + key 一起配上——只配 truststore 是"单向 TLS"。

### 2.2 Java `HttpClient`

```java
SslBundle bundle = sslBundles.getBundle("internal");   // 同时含 truststore 与 keystore
HttpClient client = HttpClient.newBuilder()
        .sslContext(bundle.createSslContext())          // 会自动出示客户端证书
        .build();
```

> `createSslContext()` 会同时装配 trust manager 和 key manager。
> 只想「信任」不想「出示」时：**不要给这个 bundle 配 keystore**（只配 truststore），
> 这样 `createSslContext()` 就不会带客户端证书。

### 2.3 Spring `RestClient` / `WebClient`

- `RestClient`（JDK HttpClient 或 Apache）：注入带 `SSLContext` 的 `ClientHttpRequestFactory`；
- `WebClient`（Reactor Netty）：`HttpClient.create().secure(spec -> spec.sslContext(...))`。
- **注意**：`-Djavax.net.ssl.trustStore` 对 Reactor Netty **不生效**，必须显式设置。

### 2.4 gRPC 客户端

```yaml
spring:
  grpc:
    client:
      channel:
        user-service:
          target: dns:///user-service:11012
          ssl:
            enabled: true
            bundle: internal
```

- `target` 用 **DNS 名**，别用 Pod IP——证书 SAN 校验的是名字；
- 目标地址里的端口是 gRPC 端口（本项目约定 `HTTP 端口 + 1000`）。

---

## 3. 证书与身份：几个硬要求

| 项 | 要求 | 常见翻车 |
| :--- | :--- | :--- |
| SAN | 必须含客户端实际连接的主机名（DNS 优先）；用 IP 连就加 IP | `No subject alternative names matching ...` |
| EKU | 服务端 `serverAuth`；双向认证两个都写 `serverAuth,clientAuth` | 单向正常，一开 mTLS 就失败 |
| 私钥格式 | PKCS#8 PEM | Spring 报"无法加载私钥" |
| 证书链 | 客户端拿到的应是完整链 | 只给叶子证书时部分实现校验失败 |
| 有效期 | 叶证书 90~365 天，CA 更长 | CA 先过期，表现为"叶子没过期但链验证失败" |
| 轮换 | 短有效期 + 自动化；文件在启动时加载，轮换后需重启（或 Boot 的 `reload-on-update`） | 手工轮换忘改一处 → 部分调用失败 |

---

## 4. 授权：mTLS 只证明"有证书"，不证明"能做什么"

启用 `want` 后，任何持有**合法 CA 签发证书**的服务都能连上。要限制"谁能调我"：

```java
X509Certificate[] chain = (X509Certificate[]) request.getAttribute(
        "jakarta.servlet.request.X509Certificate");
String cn = chain[0].getSubjectX500Principal().getName();   // 或解析 SAN
if (!ALLOWED.contains(cn)) {
    response.sendError(403, "caller not allowed");
}
```

要点：

- **只信 CA 签发是前提**，否则 CN 可以随便写；
- 白名单要可配置（`tj.mtls.http-allowed-callers`），默认只放行网关；
- `/actuator/**` 放行，否则健康检查被拦；
- 这一步是**应用层授权**，和 TLS 的 `client-auth` 是两层，不能互相替代。

---

## 5. 验证（四条命令，任何语言都适用）

```bash
# 1) 不带证书 → 必须被拒（前提是 need/require）
openssl s_client -connect host:port -CAfile internal-ca.crt
#   期望：tlsv13 alert certificate required

# 2) 带证书 → 必须通过
openssl s_client -connect host:port -CAfile internal-ca.crt \
  -cert svc.crt -key svc.key -brief
#   期望：Verification: OK

# 3) 客户端关掉校验 → 应该失败（证明校验真的开着）
#   别在生产代码里关，只在测试里验证"关了会怎样"

# 4) 身份授权：用 A 服务的证书调 B 的业务接口 → 403
```

再补一条运行时观察：服务启动日志里应能看到 `Tomcat started ... (https)` /
`gRPC server started with TLS`，以及「mTLS 已启用」。

---

## 6. 和 Service Mesh 的关系

| 模式 | 服务端 | 客户端 |
| :--- | :--- | :--- |
| 应用层 mTLS（本文） | 服务自己开 TLS + 校验证书 | 服务自己配 truststore/keystore |
| Mesh | 应用监听**明文**，代理做 mTLS | 应用直接连 `http://svc:port`，代理注入身份 |

**不要两种同时开**：应用层 TLS + 代理 TLS = TLS 套 TLS，
排查时你会看到"握手成功但请求 503"，很难定位是谁拒绝的。
迁移步骤见 [`service-mesh.md`](service-mesh.md) 第 4 节。

---

## 7. 常见坑速查

| 现象 | 大概率原因 |
| :--- | :--- |
| `PKIX path building failed` | 客户端没信任内部 CA（或用了系统默认信任库） |
| `No subject alternative names matching ...` | 证书 SAN 没有客户端连接用的名字（常见：用 IP 连、证书只签了 DNS） |
| 单向 TLS 正常，mTLS 失败 | 客户端证书缺 `clientAuth` EKU |
| 启动报"无法加载私钥" | 私钥是 SEC1，不是 PKCS#8 |
| 探针一直失败 / Pod 不 Ready | 管理端口被加密了 |
| 网关能调通、服务间调不通 | 只配了 truststore，没配客户端证书 |
| 轮换后部分请求失败 | 新旧证书并存期间，某一边没更新 |

---

## 8. 一页速查

```
服务端：cert + key + CA + client-auth
客户端：CA +（可选）cert + key
授权：  证书 CN / SAN → 允许清单（应用层）
验证：  没证书失败、带证书成功、关校验应失败、越权应 403
```
