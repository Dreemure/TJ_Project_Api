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

### 1.2 管理端口不要加密（但它到底是哪个端口）

本项目的**一个服务有三个端口**，别混：

| 端口 | 配置项 | 用途 | 谁访问 |
| :--- | :--- | :--- | :--- |
| **1001x** | `server.port` | 业务 HTTP（网关/前端最终到这里） | 网关、外部 |
| **1101x** | `spring.grpc.server.port` | gRPC（服务之间） | 其他服务 |
| **9001** | `management.server.port` | **Actuator 管理端口**，只跑 `/actuator/**` | kubelet 探针、监控 |

k8s 里的接线（见 [backend-services.yaml](../k8s/apps/backend-services.yaml)）：

```yaml
ports:
  - containerPort: 9001
    name: health
env:
  - name: MANAGEMENT_SERVER_PORT                    # "9001"
  - name: MANAGEMENT_SERVER_SSL_ENABLED             # "false"
  - name: MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED # "true"（开 liveness/readiness 分组）
  - name: MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE # "health"（只暴露健康检查）
probes:
  httpGet: { path: /actuator/health/liveness, port: health }
```

因此配置上必须保持：

```yaml
management:
  server:
    port: 9001
    ssl:
      enabled: false     # 健康检查走明文，只在内网/本机
```

**为什么不能加密：**

1. **kubelet 的探针是明文 HTTP**。9001 开了 TLS，`httpGet` 立刻失败 → Pod 永远不 Ready → 滚动更新卡死；
2. **它不对外暴露**：9001 没有挂到 Service/Ingress，只有 kubelet 与集群内监控能访问；真正的攻击面在业务端口；
3. **只暴露 `health`**：`env`、`heapdump` 这类敏感端点没开，管理端口本身很窄。

**两个容易混的点：**

- 本地直接 `java -jar` 且没设 `MANAGEMENT_SERVER_PORT` 时，Actuator 会挂在**业务端口**上（所以你 curl `1001x/actuator/health` 是通的）；k8s 里才是独立的 9001；
- 管理端口 ≠ 管理后台页面，它只是 health / info / prometheus 这类端点。

**要给它加保护时**，正确姿势不是加 TLS：

- 用 `exec` 探针或 NetworkPolicy 限制来源；
- 继续只暴露 `health`；
- 上 Service Mesh 时把 9001 排除出 sidecar（`traffic.sidecar.istio.io/excludeInboundPorts: "9001"`），否则探针会被代理拦。

### 1.2.1 Actuator 是什么（管理端口上跑的就是它）

**Spring Boot Actuator 是框架自带的「运维接口层」**：不写业务，只给应用外挂一组只读的
标准 HTTP 端点，让平台能问应用几个问题——还活着吗？能接流量吗？指标多少？证书还剩几天？

路径固定为 `/actuator/<端点名>`：

| 端点 | 回答什么 | 本项目是否暴露 |
| :--- | :--- | :--- |
| `health` | 应用与依赖（DB / Redis / MQ）是否正常 | ✅ 只暴露这一个 |
| `info` | 构建信息、版本 | ❌ |
| `prometheus` / `metrics` | JVM、HTTP、连接池、自定义指标 | ❌（需要时再加） |
| `env` / `configprops` | 生效的配置 | ❌（敏感） |
| `heapdump` / `threaddump` | 排障 | ❌（敏感） |
| `loggers` | 运行时调日志级别 | ❌ |
| `tls` / `tls-public` | **本项目自定义**：内部证书剩余天数 / 公网入口证书探测 | ❌（只在管理端口可达） |

暴露范围由 `management.endpoints.web.exposure.include` 控制——本项目配的是 `health`，
**其余端点即使存在也访问不到**。

**liveness 与 readiness 不是一回事：**

| 探针 | 回答的问题 | 失败后果 |
| :--- | :--- | :--- |
| `liveness` | 进程还活着吗？ | **重启** Pod |
| `readiness` | 现在能接流量吗？ | 从 Service **摘流量**，不重启 |

所以 liveness 不能依赖数据库（DB 挂了不该重启应用），readiness 才适合检查依赖。

**本项目通过它做三件事：**

1. 探针：`/actuator/health/liveness`、`/actuator/health/readiness`（由 `MANAGEMENT_ENDPOINT_HEALTH_PROBES_ENABLED=true` 开分组）；
2. 依赖健康：`health` 里的 `db` / `redis` / `rabbit` 组件，用来验证加密链路真的连通；
3. 自定义端点：`TlsCertificateMonitor` 挂在 `/actuator/tls`（内部证书剩余天数），
   `PublicTlsCertificateMonitor` 挂在 `/actuator/tls-public`（公网入口证书探测），
   对应指标 `tls_certificate_remaining_days` / `tls_public_certificate_remaining_days`。

**安全边界**：Actuator 是给平台看的，不是给用户看的——独立端口、只暴露 `health`、
不挂 Service/Ingress、用 HTTP 由网络边界保护。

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

### 3.1 CN 是什么（以及为什么不能只看 CN）

**CN = Common Name**，是证书「主体（Subject）」里的一个字段。Subject 是一串
Distinguished Name（DN），形如：

```
subject=CN=course-service, O=TJ_Project_Api
```

三个常见误解：

1. **CN 不是主机名校验的依据。** 现代 TLS 校验「你连的地址是不是它」看的是
   **SAN（Subject Alternative Name）**，不是 CN（RFC 6125、CA/Browser Forum 都已放弃 CN 作为主机名校验）。
   SAN 可以同时放多个名字（DNS + IP），CN 只能放一个。
2. **本项目里两者分工明确**：
   - **TLS 握手**：客户端校验 **SAN** 是否包含自己连接的主机名（连 `course-service` 就看 DNS SAN）；
   - **应用授权**：服务端从对端证书里取 **CN**（`course-service`），判断"哪个服务在调我"。
3. **CN 可以随便写，但只有被你的 CA 签过才可信。** 所以授权的前提是"信任链里只有内部 CA"，
   而不是"CN 看起来对"。

看一张证书到底写了什么：

```bash
openssl x509 -in docker/tls/course-service.crt -noout -subject -ext subjectAltName
# subject=CN=course-service, O=TJ_Project_Api
# DNS:course-service, DNS:course-service.tj-spring, DNS:localhost, IP Address:127.0.0.1
```

> 结论：**SAN 决定"握手能不能成"，CN 决定"业务允不允许"**。
> 只签 CN 不写 SAN，一定会失败在握手阶段；只信 CN 不看 CA，等于没做认证。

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

---

## 9. 本项目实例：每个服务怎么用 mTLS

### 9.1 每个服务同时是服务端和客户端

| 角色 | 它要做什么 | 项目里由谁完成 |
| :--- | :--- | :--- |
| **服务端**（被别人调） | 出示自己的证书；用 CA 验证调用方；按 CN 放行 | 启动器自动配 `server.ssl` 与 `spring.grpc.server.ssl`；HTTP 走 `MtlsCallerVerificationFilter`，gRPC 走 `ServiceIdentityServerInterceptor` |
| **客户端**（调别人） | 信任内部 CA；出示**自己的**证书 | bundle 同时带 truststore + keystore；配了 `spring.grpc.client.channel.*.target` 的通道，启动器自动补 `ssl.enabled=true` + bundle |

> 每个服务**只有一张证书**，它天然代表自己：course 调 user 时出示的就是 `course-service.crt`，
> user 侧看到的 CN 就是 `course-service`。不需要"每次调用选身份"。

### 9.2 一次跨服务调用的完整链路

```text
浏览器 ──HTTP + JWT──> 网关（入站不要求客户端证书：浏览器拿不到）
  网关出示 gateway-service.crt ──HTTPS──> course-service:10013
    course 的 filter：验链 + CN=gateway-service → 放行
  course 出示 course-service.crt ──gRPC/TLS──> user-service:11012
    user 的拦截器：验链 + CN 在允许清单 → 放行
```

每一跳都是同一件事：**客户端出示自己的证书，服务端用 CA 验链 + 按 CN 授权**。

### 9.3 调用矩阵（按注入的 gRPC 客户端整理）

| 服务 | 它调用的下游（全部 gRPC + mTLS） |
| :--- | :--- |
| gateway | 所有服务（HTTP + mTLS） |
| auth | user |
| user | course、trade |
| course | user、trade、learning、exam |
| trade | user、course、pay、promotion |
| learning | course、user、message、remark、search |
| exam | course、user |
| media | course、learning、user |
| message | user |
| remark | course、learning、message |
| search | course、user |
| aigc | course、search、trade |

**没有纯消费者**：上表每一行的服务，既在左侧被别人调，也在右侧调别人。

### 9.4 身份语义：证书代表服务，不代表用户

| 问题 | 由谁回答 |
| :--- | :--- |
| "这个请求是哪个**服务**发来的？" | mTLS 证书的 **CN**（`ServiceIdentityServerInterceptor` / `MtlsCallerVerificationFilter`） |
| "这个请求是哪个**用户**发的？" | JWT → `user-info` 头 → `@PreAuthorize` |
| "这个用户能不能做这件事？" | 业务鉴权（角色/权限），与 mTLS 无关 |

**这两层不能互相替代**：mTLS 防"别的服务冒充"，JWT 防"别的用户冒充"。

### 9.5 新增一个服务 / 一条调用的清单

1. `gen-internal-pki.ps1` 给它签证书（SAN 含服务名 + localhost + 127.0.0.1）；
2. 证书放进 key 目录（本地 `docker/tls/`，k8s `/app/keys`）；
3. 它要调别人：在 Nacos 配 `spring.grpc.client.channel.<name>.target`（启动器自动补 SSL）；
4. 别人要调它：把调用方 CN 加进允许清单（HTTP 默认只有 `gateway-service`）；
5. 启动后确认日志：`内部链路 TLS 已启用` + `mTLS 已启用`；
6. 验证：不带证书 → `alert certificate required`；带证书 → OK；越权 CN → 403。

### 9.6 四个最容易搞错的点

1. 只配服务端、客户端不出示证书 → `require` 直接拒（表现为握手失败，不是 403）；
2. 用 IP 连接但证书 SAN 没写 IP → `No subject alternative names matching`；
3. 把 mTLS 当用户认证 → 服务内越权照样发生；
4. 管理端口也加密 → 9001 探针失败，Pod 永远不 Ready。

---
