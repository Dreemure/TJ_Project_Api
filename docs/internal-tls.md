# 内网链路 TLS / mTLS 改造记录

> 目的：把"数据传输安全"补齐到 HTTPS 真正覆盖不到的内网那几跳。
> 适用前提：**前端请求方式不变**（仍然只调网关同一个域名、只带 `Authorization` 头），
> **鉴权模型不变**（网关验 JWT → 注入 `user-info` → SDK 解 `user-info` → `@PreAuthorize`）。
> 本改造只换"传输层"，不引入请求签名、不改任何接口契约、不要求前端改代码。
>
> ⚠️ **后续修订（勿只读本文档）**：本文档讲的是**服务间**那几跳。
> 后来**另加了浏览器 → 网关的请求签名**（ES256 / DPoP 风格），原因是浏览器
> **无法使用客户端证书** —— 与服务间的问题不同，因此手段也不同。
> 见 [`request-signing.md`](request-signing.md)；两者的分工见
> [`security-rollout.md`](security-rollout.md) §5 的修订说明。
>
> 当前 Kubernetes 部署的证书生成和验收步骤见 [安全加固落地说明](security-hardening.md) 与 [部署手册](kubernetes-deployment.md)。
>
> 在纠结「继续用本机制，还是换成 Service Mesh」？先读
> [`service-mesh.md`](service-mesh.md)：它用三个实验讲清服务间 mTLS 的四个旋钮，
> 再对比 mesh 能替换什么、本项目怎么迁移与试点。
>
> 想知道「服务之间具体怎么接线」（服务端/客户端/授权/验证分别要做什么），
> 见 [`mtls-between-services.md`](mtls-between-services.md)。

---

## 0. 现在的默认行为：有证书就加密，没证书照旧能跑

**这一节是 2026-11 的更新，优先级高于下面所有"手工开开关"的旧描述。**

开关不再靠人记：`tj-common` 里的
`InternalTlsEnvironmentPostProcessor`（启动前执行）会看钥匙目录说话。

| 钥匙目录里有什么              | 结果                                                          |
| ----------------------------- | ------------------------------------------------------------- |
| CA + 服务证书 + 私钥，三件套齐 | **自动启用 mTLS**：HTTP 服务端、gRPC 服务端/客户端、网关下游全部加密并互相验身份 |
| 缺任意一件（或目录不存在）     | **自动退回明文**，打一行 INFO 说明缺哪一件，服务照常启动         |

**默认档是 mTLS，不是「只加密」。** 单向 TLS 只保证线路被加密、不保证对面是谁，
而 gRPC 上的 `user-info` 头是明文 JSON —— 只要谁都能连上 1101x 端口，就能自称任意用户。
所以证书齐了之后的默认取值是：

| 位置 | 默认 | 理由 |
| :--- | :--- | :--- |
| gRPC 服务端 | `client-auth=require` | 服务之间都走 bundle，天然都带证书；没有证书直接握手失败 |
| 业务 HTTP 端口 | `client-auth=want` | 探针/端口转发不能带证书，身份交给应用层过滤器 |
| 应用层调用方授权 | `tj.mtls.enabled=true` | 按证书 CN 判断「谁能调我」，默认只放行 `gateway-service` |
| **网关入站** | `client-auth=none` | 浏览器/小程序/`mp-api` 拿不到客户端证书；网关对**下游**仍是 mTLS |

临时退回「只加密」排查时：`TJ_TLS_CLIENT_AUTH=none`、`TJ_HTTP_CLIENT_AUTH=none`、
`TJ_MTLS_ENABLED=false`；`/actuator/**` 始终豁免证书要求，探针不受影响。

> ### ⚠️ 证书必须「全量补齐」或「一个都不要放」，不要只补一部分
>
> 探测是**逐服务**判断的：有证书的服务会按 mTLS 去连下游，而没证书的下游仍然监听明文，
> 于是那一次 gRPC 调用直接失败在握手阶段（`SSLHandshakeException` / `tlsv13 alert certificate required`）。
>
> 这个半吊子状态比**全明文**更难排查：链路里一部分通、一部分不通，报错都在 TLS 层，
> 看起来像"证书配错了"，实际只是"还有服务没发证书"。
>
> 所以 `docker/tls/` 里应该是完整的 **15 套**（14 个业务服务 + 网关），
> 或者干脆清空、让所有服务一起回到明文。本地一次性生成：
>
> ```powershell
> ./docker/scripts/generate-local-security.ps1   # 生成 14 张服务证书 + 内部 CA（需要 openssl）
> ```
>
> 检查当前覆盖了多少套（少一个都算不完整）：
>
> ```powershell
> Get-ChildItem docker/tls/*.crt |
>   Where-Object { $_.BaseName -ne 'internal-ca' } |
>   Select-Object -ExpandProperty BaseName
> ```

查找顺序（都可以用变量覆盖）：

1. `--tj.security.internal-tls.key-directory=...` / `TJ_TLS_KEY_DIR`；
2. 都没设时依次看 `keys/` → `docker/tls/`（后者正是
   `docker/tls/gen-internal-pki.ps1` 的默认输出目录，所以本地跑服务不必再设路径）；
3. 显式给了 `TJ_TLS_CA` / `TJ_TLS_CERT` / `TJ_TLS_KEY` 时以显式值为准。

三种模式：`tj.security.internal-tls.mode`（或 `TJ_TLS_MODE`）取 `auto`（默认）/ `on` / `off`。
`off` 用于排查"是不是 TLS 造成的"，`on` 用于"证书在、但我要它现在就开"。

**显式开关永远优先**：只要环境里已经有 `TJ_TLS_ENABLED`（k8s 的 `tj-security-secret`
一直这么设），探测就不会参与 —— 所以**已部署环境的行为与改造前完全一致**，
自动探测只作用于"没人设过"的环境（本地、新环境）。

### 为什么这样设计

- **默认关闭 + 手工开**在实践中等于"永远明文"：本地没人去设那个变量。
- **默认开启**又会让"克隆下来直接启动"必然失败（证书是运行时材料，不进仓库）。
- 所以判据不是"默认值取哪个"，而是**证书在不在**：加密能力与部署物料绑定，而不是与人记不记得绑定。

### 本地怎么用

```powershell
# 一次性：生成内部 CA + 15 套服务证书（14 个业务服务 + 网关，写到 docker/tls/，已被 .gitignore 排除）
./docker/scripts/generate-local-security.ps1

# 之后直接启动任意服务即可 —— 自动探测会找到 docker/tls/
java -jar tj-auth/target/tj-auth-0.0.1-SNAPSHOT.jar
```

启动日志里会有一行写明当前是 `已启用（探测到完整证书三件套（docker/tls））`
还是 `未启用（缺少 … ）`。自签证书浏览器会告警，属预期。

### 刻意不碰的边界

- **管理端口保持明文**：k8s 探针是 `httpGet :9001/actuator/health/*`，
  把管理端口也加密等于让 Pod 永远不 Ready。
- **数据库 / Redis / RabbitMQ / Elasticsearch 的 TLS** 是各自客户端的事，不走本机制。
  默认档：MySQL 强制 TLS，其余明文；用 `TJ_DATA_PLANE_TLS=true` 一键切到数据面全加密。
  详见 [`data-plane-tls.md`](data-plane-tls.md)。Nacos 自身的 8848/9848 仍是明文（社区版限制）。
- **公网入口**（Ingress）需要域名和证书，见 [`ingress-tls.md`](ingress-tls.md)
  —— 这一跳不经过本机制，得单独启用。

### 怎么验证它真的生效

自动化测试（随 `mvn test` 跑）：

- `tj-common` 的 `InternalTlsHttpsIntegrationTest` 起真实 Tomcat 做四项断言：
  证书齐全时 `https` 能通、同一端口上的明文请求拿不到业务响应（证明真的加密了）、
  缺证书时 `http` 能通且一个 TLS 键都没写、显式 `TJ_TLS_ENABLED=false` 时听人的。
- `tj-common` 的 `InternalTlsEnvironmentPostProcessorTest` 覆盖 auto/on/off 与「缺哪一件」的组合，
  并断言启用时 HTTP / gRPC / 网关下游 / Nacos 注册这几处的配置键都被写上。
- `tj-gateway` 的 `UpstreamTlsConfigTest` 验证同一套 PEM 能被 Netty 解析成下游客户端上下文；
  `LoadBalancerTlsSchemeTest` 验证 `secure=true` 的实例会被解析成 `https://`。

另外做过一次手工端到端验收（真实网关进程，不在 CI 里）：本机起一个**要求客户端证书**的
HTTPS 下游，网关用 `lb://` 路由 + 内部 CA/客户端证书去调它，返回
`TLS_OK caller=gateway-service` —— 说明「选协议、信任内部 CA、出示客户端证书」三件事
同时成立；把同样的配置去掉后失败于 `PKIX path building failed`，正反对照成立。

### 真实环境实测记录（2026-11，Docker 全套）

环境：Nacos 3.1.1（standalone + 鉴权）、MySQL 8.4（`db/schema.sql` 初始化）、本机 Redis，
跑起来 **user-service / auth-service / gateway** 三个真实服务。

跑通的链路：

| 验证项 | 证据 |
| :--- | :--- |
| 服务自身 HTTPS | 日志 `Tomcat started on port 10012 (https)`；明文请求打同一端口返回 400 |
| gRPC 服务端 TLS | `openssl s_client -connect 127.0.0.1:11012` → `Peer certificate: CN=user-service`、`Verification: OK` |
| gRPC 客户端 TLS | auth 的登录流程（`userGrpcClient.queryUserDetail`）到达业务层，返回「登录信息有误」而非 TLS 错误 |
| 网关 → 服务 `lb://` 自动 https | Nacos 实例 metadata `secure=true`；网关确实以 HTTPS 连接下游（见下面的坑 1） |
| **mTLS 是默认档，且真的在拦** | 三服务不开任何额外开关直接启动：gRPC 不带客户端证书 → `tlsv13 alert certificate required`（alert 116）；直连服务 HTTP 不带证书 → `403 {"msg":"缺少客户端证书"}`（应用层 CN 授权） |
| **网关入站不受 mTLS 影响** | 网关 `client-auth=none`，无证书的请求仍能进来；它用自己的客户端证书去调下游，服务侧按 CN=`gateway-service` 放行 |
| 全链路 | `网关 → auth →（gRPC mTLS）→ user` 到达业务层；`网关 → user` 的请求通过 CN 授权后才进入业务代码 |
| 证书到期监控 | 启动打出一行 `内部 TLS 证书有效，剩余 364 天（到期 …）` |

**实测踩到的两个坑（生产环境同样会踩）**：

1. **Nacos 注册的 IP 必须在证书 SAN 里。**
   本机默认把第一个非回环地址（这里是 IPv6）注册进 Nacos，而证书 SAN 只有
   `127.0.0.1` / 服务名 → 网关 `lb://` 握手失败：
   `No subject alternative names matching IP address 2408:... found`。
   三种解法任选：用 **Service DNS** 作为目标（k8s 的 `gateway-service.yaml` 就写
   `https://服务名:端口`，正是为了这个）、给证书加该 IP 的 SAN、或
   `spring.cloud.nacos.discovery.ip` 把注册地址固定下来。
   **这也解释了为什么 k8s 的路由不直接用 `lb://`：`lb://` 会把实例 IP 当目标，
   而证书是签给服务名的。**
2. **网关取 JWKS 这一跳也要 https（或者本地钉公钥）。**
   auth 已经是 https 时，网关若仍走 `http://auth-service.../jwks` 会失败。
   k8s 一直用 `tj.auth.jwt.public-key-path` 钉住本地公钥，本地实测也必须这么配。

> 顺带排除一个误会：gRPC health 探针在**明文**实例上也会刷
> `Connection refused`，与 TLS 无关，是既有噪音，不在本次改造范围内。

> **Nacos 种子配置已收敛为单一来源**：`docker/nacos/` → `scripts/generate-nacos-configmap.mjs`
> → `k8s/infra/nacos-config-source.yaml`（原来它还内嵌在 `platform-config.yaml` 里，靠手同步）。
> CI 用 `--check` 卡住漂移。这样「本地导入了新配置、集群里还是旧配置」这类问题不会再出现 ——
> 而它恰好会表现为「某个 TLS 开关在集群里怎么配都不生效」，是最难查的一类。

---

## 1. 为什么需要这一步

下表记录内网加密改造前的链路。当前 Kubernetes 可用 Ingress 终止公网 HTTPS，网关与业务服务通过内部 TLS 通信。

| 内网跳                                   | 现状                                                      | 风险                                                     | 处理                                             |
| ---------------------------------------- | --------------------------------------------------------- | -------------------------------------------------------- | ------------------------------------------------ |
| 网关 → auth 的 `/jwks`（取验签公钥）     | 曾是明文 `http://host:port/jwks`                          | 中间人替换"验签公钥"→ 可伪造任意 token（比不验签更危险） | **已修**：网关默认改用本地公钥；明文拉取默认拒绝 |
| 网关 → 各业务服务的 HTTP 路由（`lb://`） | 明文                                                      | 内网可窃听/改包；Token 也会被内网看到                    | 本清单第 2/3 步                                  |
| 服务 ↔ 服务的 gRPC（`HTTP 端口 + 1000`） | 明文，且身份头 `user-info` 是**明文 JSON 且服务端零校验** | 谁能连上 gRPC 端口就能冒充任意用户                       | 本清单第 3 步（mTLS 是这条的前提）               |
| 外部 → 网关                              | 公网入口终止 HTTPS                                         | —                                                        | Kubernetes 可由 Ingress 终止 TLS                |

结论：**"只靠 HTTPS"要成立，前提是 HTTPS 铺满每一跳**；否则内网任意一个被突破的容器/进程
都能改包、甚至直接伪造身份。**服务之间**这里不做请求签名 —— 传输层（mTLS）已经把
机密性与服务身份都给到了，再加签名是重复投入。改用传输层方案。

（浏览器 → 网关那一跳是另一回事：浏览器拿不到客户端证书，只能靠签名补，
见 [`request-signing.md`](request-signing.md)。）

---

## 2. 第一步：先做零风险的收敛（无业务改动）

1. **验签公钥钉在网关本地** —— 已完成：`tj.auth.jwt.public-key-path: classpath:keys/public_key.pem`
   （生产建议与 auth 共用挂载文件：`file:/app/keys/public_key.pem`）。
2. 业务 HTTP 和 gRPC 使用集群内 Service。管理端口使用 `kubectl -n tj port-forward`。
3. Nacos 启用认证。集群内学习环境凭据由 Kubernetes Secret 提供。
4. 数据库账户通过初始化 Job 创建。业务 Pod 从单独的 Secret 键读取各自的数据库密码。

---

## 3. 第二步：内部单向 TLS（先加密，不做双向认证）

### 3.1 生成内部 CA 与各服务证书（一次性）

```powershell
./k8s/generate-security-secrets.ps1
```

服务证书的 SAN 包含 Kubernetes Service 使用的短 DNS 名。每个 Pod 挂载与其服务身份对应的 Secret。

### 3.2 每个服务装载证书（SSL Bundle，PEM 形式）

```yaml
spring:
  ssl:
    bundle:
      pem:
        internal: # bundle 名字，下面各协议引用它
          keystore:
            certificate: file:/app/keys/${spring.application.name}.crt
            private-key: file:/app/keys/${spring.application.name}.key
            # private-key-password: ${TLS_KEY_PASSWORD}   # 私钥加密时填
          truststore:
            certificate: file:/app/keys/internal-ca.crt # 内部 CA，用于校验对端/自身链
```

### 3.3 让 HTTP 与 gRPC 都用上这个 bundle

```yaml
server: # 服务自身 HTTP 端口（网关路由 /auth/** 等会走这里）
  ssl:
    enabled: true
    bundle: internal

spring:
  grpc:
    server: # gRPC 服务端（默认端口 = HTTP 端口 + 1000）
      ssl:
        enabled: true
        bundle: internal
        client-auth: none # 第一步先单向 TLS；第三步改 optional/require
    client:
      channel:
        user-service: # 通道名 = spring.grpc.client.channel.<服务名>.target 里用的那个名字
          ssl:
            enabled: true
            bundle: internal
```

### 3.4 网关路由到服务改成 https

当前 Kubernetes 部署使用 Service DNS 指定下游 HTTPS 地址及证书校验名称。下面是迁移前基于发现客户端的实验结论（详见 [`security-rollout.md`](security-rollout.md) §4.1）。

>
> **1. `lb://服务名` 的写法不用改。** `lbs://` 不是真实存在的 scheme
> （扫描 61 个 spring-cloud jar 零命中），照抄会得到"未知协议"的路由。
>
> **2. 协议由「服务实例自身的 URI」决定。** 实测：
>    - 实例 URI 给 `http://...` → 网关连的是 http 那个口；
>    - 实例 URI 给 `https://...` → 网关连的是 TLS 那个口（握手失败时报
>      `PKIX path building failed`，这恰好证明它确实换成了 HTTPS）。
>    所以要把服务注册成 `https://`，而不是改路由的 uri。
>
> **3. ⚠️ `-Djavax.net.ssl.trustStore` 对网关无效。** 网关的上游调用走 Reactor Netty，
>    它不读那个 JVM 系统属性 —— 配了也仍然报 `PKIX path building failed`，
>    报错位置在 Netty 的 `SslHandler` 里，很容易误判成"证书配错"。
>    **正确做法**是显式构造信任内部 CA 的 Netty `HttpClient` 并通过 `WebClient.Builder`
>    交给网关（完整可用的配置类见 `security-rollout.md` §4.1）。
>
> **4. 仍需在真实 Nacos 环境确认的一点**：Nacos 的服务实例注册是否携带 scheme。
>    上面的实验用 `SimpleDiscoveryClient` 通过配置声明 URI，scheme 可控；
>    Nacos 走心跳注册，未必带 scheme。若不带，`lb://` 会退回 http，
>    需要用 LoadBalancer 的 hint（`spring.cloud.loadbalancer.clients.<svc>.hint=https`）补上。

> 落地顺序建议：先给 **gRPC** 开 TLS（这条链路的身份伪造风险最高，且不依赖网关），再给 HTTP 路由开；
> 每步只改一个服务的配置、观察行后再推广，任一步异常都能单点回滚。

---

## 4. 第三步：升级为 mTLS（服务身份互认）

把 `client-auth` 打开，服务端要求客户端出示证书；客户端侧同样带上 keystore/truststore：

```yaml
spring:
  grpc:
    server:
      ssl:
        client-auth: require # none → optional（观察期）→ require（强制）
server:
  ssl:
    client-auth: need # servlet 端同理
```

要点：

- **先 `optional` 观察**：既能收证书、也放行没证书的调用，看日志确认全部服务都已带证书，再切 `require`。
- 证书里的 `CN`/SAN 就是**服务身份**，比共享密钥强：不需要在配置里散落服务间口令。
- 轮换：叶证书默认有效期为 90 天，操作步骤见 [内部 PKI 运维说明](../docker/tls/README.md)。
- **gRPC 的 `user-info` 头只有在 mTLS 下才谈得上可信** —— 单向 TLS 只保证"连接加密"，
  不保证"对面是谁"；只有 mTLS 才能确认"这条 gRPC 调用确实来自受信服务"，
  否则任何能连上端口的进程都能自称任意用户。

---

## 5. 本清单已核对的配置键（本机 Spring Boot / spring-grpc 4.1.1 jar 反编译核对）

| 用途                 | 配置键                                                                                                                                          |
| -------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------- |
| 证书/密钥装载（PEM） | `spring.ssl.bundle.pem.<bundle>.keystore.certificate`、`.keystore.private-key`、`.keystore.private-key-password`、`.truststore.certificate`     |
| servlet 服务端 TLS   | `server.ssl.enabled`、`server.ssl.bundle`、`server.ssl.client-auth`（另有 `server.ssl.certificate` / `trust-certificate` 等直接指定文件的写法） |
| gRPC 服务端 TLS      | `spring.grpc.server.ssl.enabled`、`.bundle`、`.client-auth`（`NONE/OPTIONAL/REQUIRE`）、`.secure`                                               |
| gRPC 客户端 TLS      | `spring.grpc.client.channel.<通道名>.ssl.enabled`、`.bundle`                                                                                    |

当前集群的网关与下游握手、业务授权和健康探针按 [Kubernetes 验收步骤](security-rollout.md#当前-kubernetes-验收) 核对。

---

## 6. 明确不做 / 仍需知道的残留风险

- ~~**不引入请求级签名**：因此**不防重放**~~ ⚠️ **这一条已过期**：
  Web 端现在**有**请求签名（ES256 / DPoP 风格，见 `docs/request-signing.md`），
  并且**带 nonce 防重放**（`RequestSignFilter` 用 Redis `setIfAbsent` 原子占位，
  并发重放不会双放行）。mTLS 层本身仍然不防重放 —— 两者是叠加关系，不是替代。
  仍然不提供的是"不可抵赖"的审计证据（持有者证明，非签名者证明）。
  真需要这两点时，才值得付出规范串、nonce 存储、密钥轮换的成本（跨公司接口、支付回调等场景）。
- **不防"被入侵的合法对端"**：mTLS 只证明"是谁"，不证明"它此刻想干的是对的"；
  业务侧仍然必须以服务端为准做校验（金额、归属、状态），并保留网关的路径级鉴权。
- **前端用户改自己的请求**：传输层与签名都解决不了，只能靠服务端权威校验 + 越权检查。
