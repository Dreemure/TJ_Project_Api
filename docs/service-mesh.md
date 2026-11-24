# Service Mesh 与内部 mTLS：怎么选、怎么学、怎么迁

> 适用场景：你在纠结「继续用应用内 mTLS，还是上 Service Mesh（Istio / Linkerd）」。
>
> 先说结论：**两者不是替代关系，是「手写」与「平台化」的关系**。
> Mesh 把 mTLS、证书轮换、身份授权、流量治理变成基础设施能力；
> 但它只在 k8s 里生效，管不到 compose/本地，也管不到数据库和浏览器。
>
> 相关文档：[内部链路 TLS](internal-tls.md) · [数据面加密](data-plane-tls.md) · [请求签名](request-signing.md)

---

## 1. 先搞懂服务间 mTLS（建议按这个顺序学）

### 1.1 所有 TLS 配置只有四个旋钮

| 旋钮 | 含义 | 客户端 | 服务端 |
| :--- | :--- | :--- | :--- |
| 信任谁 | truststore（CA） | 必须有 | mTLS 时也要 |
| 我是谁 | keystore（cert + key） | 出示证书时需要 | 必须有 |
| 验不验名字 | hostname verification / SAN | 必须开 | 一般不用 |
| 要不要证书 | client-auth：`none` / `want` / `need` | — | `none/want/need` |

**Ngix 叫 `ssl_verify_client`，Redis 叫 `--tls-auth-clients`，Spring 叫 `server.ssl.client-auth`——全是这四个旋钮的方言。**

### 1.2 用现有项目做三个实验（半小时）

前提：服务已用内部证书启动（`docker/tls/` 存在，日志有「内部链路 TLS 已启用」）。

```bash
# 实验 1：不带客户端证书 → gRPC 端口必须拒绝（require）
openssl s_client -connect 127.0.0.1:11011 -CAfile docker/tls/internal-ca.crt -alpn h2
#   期望：tlsv13 alert certificate required

# 实验 2：带上证书 → 握手通过
openssl s_client -connect 127.0.0.1:11011 -CAfile docker/tls/internal-ca.crt \
  -cert docker/tls/gateway-service.crt -key docker/tls/gateway-service.key \
  -alpn h2 -brief
#   期望：Verification: OK / Peer certificate: CN=user-service

# 实验 3：HTTP 业务口是 want + 应用层按 CN 授权
#   拿 auth-service 的证书去调 user-service 的业务接口 → 握手成功，但业务返回 403
printf 'GET /users/v1/profile HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n\r\n' | \
  openssl s_client -connect 127.0.0.1:10012 -CAfile docker/tls/internal-ca.crt \
  -cert docker/tls/auth-service.crt -key docker/tls/auth-service.key -quiet
#   期望：{"code":403,"msg":"缺少客户端证书"} 或“调用方不被允许”
```

看清三件事就够了：

1. **加密**由 TLS 完成；**身份**由证书完成——两件事；
2. `require` 才会强制；`want` 只加密不强制，必须再叠一层应用授权；
3. 应用层授权看的是**证书 CN**，所以「谁能连上端口」和「谁能调接口」是两回事。

### 1.3 然后你就知道 mesh 在替你做什么

> 想先看「服务之间具体怎么接线」（服务端/客户端/授权/验证），
> 见配套文档 [`mtls-between-services.md`](mtls-between-services.md)。

Mesh 把上面的「签发、分发、轮换、校验、授权」全部搬进数据面代理（Envoy），
把身份从「你们自己定的 CN」换成 **SPIFFE**：

```
spiffe://cluster.local/ns/<namespace>/sa/<service-account>
```

对照关系：

| 应用层 mTLS（现在） | Mesh（之后） |
| :--- | :--- |
| 证书文件挂载 `/app/keys/*.crt` | 由控制面签发，内存分发，不落盘 |
| `CN=gateway-service` 白名单 | `AuthorizationPolicy` 按 SPIFFE ID 授权 |
| 手动轮换（脚本 + 到期监控） | 自动轮换（短有效期） |
| 重试/超时写在代码里 | VirtualService / DestinationRule 声明 |

---

## 2. 两套方案对比

| 维度 | 应用层 mTLS（现状） | Service Mesh |
| :--- | :--- | :--- |
| 生效范围 | k8s + compose + 本地 | **仅 k8s** |
| 证书生命周期 | 自己管（脚本/Secret/监控） | 控制面自动 |
| 身份粒度 | 证书 CN | ServiceAccount（SPIFFE） |
| 授权 | 手写过滤器 + 白名单 | AuthorizationPolicy |
| 流量治理 | 代码里散落 | 声明式（重试/超时/熔断/灰度） |
| 可观测性 | 自己接 micrometer | 代理侧 L7 指标 + 追踪 |
| 应用侵入 | 需要配置与证书挂载 | 应用**无感** |
| 运维成本 | 低（但代码多） | 高（多一个控制面） |
| 学习价值 | 理解 TLS 每一层 | 理解生产级平台 |

---

## 3. Mesh 能替换 / 不能替换

**能替换**：内部 mTLS、证书轮换、CN 授权、重试/超时/熔断、L7 指标。

**不能替换**：
- 对外入口 TLS（Ingress/网关仍是证书）；
- 浏览器请求签名（ES256）、JWT（应用层身份）；
- **到 MySQL / Redis / RabbitMQ / ES 的 TLS**（mesh 只管 Pod 间；到外部中间件要单独配 ServiceEntry + 客户端证书，不是自动的）；
- compose/本地环境；
- PQC/国密合规（mesh 只是 TLS 1.3，没有原生 ML-KEM）。

---

## 4. 如果真要迁：本项目改什么

### 4.1 关掉应用层 mTLS（k8s 内）

| 项 | 改成 | 注意 |
| :--- | :--- | :--- |
| `TJ_TLS_ENABLED`（tj-security-secret） | `false` | compose 仍保持 `true` |
| `TJ_MTLS_ENABLED` | `false` | 过滤器关闭，改由 AuthorizationPolicy |
| `TJ_HTTP_CLIENT_AUTH` / `TJ_TLS_CLIENT_AUTH` | `none` | 由 mesh 做 STRICT mTLS |
| `gw.upstream-tls.*` | 关闭 | 网关到服务走 mesh |
| `spring.cloud.nacos.discovery.secure` | `false` | 否则网关还会尝试 https 直连 |
| 证书 Secret（`tj-tls-*`） | 可以删 | **但 `/app/keys` 里的 JWT 密钥要保留**，别把整个卷删了 |
| 管理端口 9001 | 排除出 mesh | `traffic.sidecar.istio.io/excludeInboundPorts: "9001"`，或依赖 `rewriteAppHTTPProbe` |
| gRPC 端口 | `appProtocol: grpc` | 让代理按 HTTP/2 处理 |

### 4.2 网关路由要改成 http（这是唯一的代码改动）

[k8s 转换脚本](../scripts/generate-nacos-configmap.mjs) 目前把 `lb://svc` 固定改写为 `https://svc:port`
（因为应用层 TLS 时代必须这样）。mesh 模式下应改为 `http://svc:port`，否则网关会对着 mesh 再套一层 TLS。

**改法**：给生成器加 `--scheme http|https`（或按 `TJ_TLS_ENABLED` 决定），CI 里两种模式各校验一次。

### 4.3 授权策略替代 CN 白名单

```yaml
apiVersion: security.istio.io/v1
kind: AuthorizationPolicy
metadata: { name: allow-gateway, namespace: tj }
spec:
  selector: { matchLabels: { app.kubernetes.io/name: user-service } }
  action: ALLOW
  rules:
    - from:
        - source:
            principals: ["cluster.local/ns/tj/sa/gateway-service"]
```

---

## 5. 试点（不要一上来全量）

1. 新建 namespace `tj-mesh`，只放 **auth + user + gateway** 三个服务；
2. 开注入（`istio-injection=enabled` 或 Linkerd 的 `linkerd.io/inject=enabled`）；
3. 验收：
   - `istioctl analyze -n tj-mesh` 无告警；
   - `istioctl proxy-status` 全部 SYNCED；
   - `istioctl authn tls-check <pod>` 显示 mTLS；
   - 网关 → user 正常，**直接 curl Pod IP 被拒**；
   - `kubectl exec` 里确认没有 TLS 证书文件（身份来自代理）；
4. 跑通后再加 2 个服务，最后再全量；
5. 回滚：关注入 + 把 `TJ_TLS_ENABLED` 改回 `true` + 恢复证书挂载（一条命令的事，前提是应用层那套没删）。

---

## 6. 选型

| 方案 | 优点 | 适合 |
| :--- | :--- | :--- |
| **Istio ambient**（ztunnel + waypoint） | 无 sidecar、资源省、L4 mTLS 自动 | 单节点/资源紧、14 服务的学习集群 |
| **Istio sidecar** | L7 策略最全、灰度/故障注入完善 | 需要精细流量治理 |
| **Linkerd** | 最轻、安装最快、mTLS 开箱即用 | 先建立直觉、再决定要不要 Istio |

**学习项目建议**：先用 Linkerd 在 kind 上跑 2~3 个服务（一天能装完），
再对比 Istio ambient；不要第一天就上 Istio sidecar 全量。

---

## 7. 常见坑

| 坑 | 现象 | 处理 |
| :--- | :--- | :--- |
| 应用 mTLS 和 mesh 同时开 | TLS 套 TLS，要么 503 要么排查不出谁拒绝 | 二选一，绝不同时 |
| 探针被 sidecar 拦 | Pod 一直 NotReady | 排除 9001，或开 `rewriteAppHTTPProbe` |
| gRPC 端口没标协议 | 被当 TCP 透传，L7 策略失效 | `appProtocol: grpc` |
| 日志源 IP 变 127.0.0.1 | 审计/限流失效 | 用 `X-Forwarded-For` 或 mesh 的 telemetry |
| Nacos 还标 `secure=true` | 网关对 mesh 再套 TLS | 改成 false |
| 把 JWT 密钥卷一起删了 | 登录全挂 | 证书与 JWT 密钥分开管理 |
| 单机资源不够 | OOM / Pod 驱逐 | ambient 或减少服务、降 JVM 内存 |

---

## 8. 什么时候值得上

**值得**：
- 部署以 k8s 为主；
- 想删掉自写的证书分发/轮换/CN 授权代码；
- 需要灰度、重试、熔断这类统一治理；
- 团队愿意维护一个控制面。

**不值得**：
- 主要靠 compose/本地跑；
- 机器资源紧张（14 服务 + 中间件已经吃满）；
- 只想理解 mTLS 本身——那先做第 1 节的三个实验，收益更大、成本更低。

---

## 9. 建议的学习路径

| 步骤 | 内容 | 时间 |
| :--- | :--- | :--- |
| 1 | 四个旋钮 + 三个实验（第 1 节），能说清「加密」与「身份」的区别 | 半天 |
| 2 | 读 `InternalTlsEnvironmentPostProcessor` 与 `MtlsCallerVerificationFilter`，改开关观察行为 | 半天 |
| 3 | kind 上装 Linkerd（或 Istio ambient），只注入 auth + user | 1~2 天 |
| 4 | 对比两种模式的排查体验，再决定是否全量迁移 | 1 天 |

**判断标准**：如果你能不看文档就说清「请求被谁拒绝、为什么」，
说明你真正理解了——这时候选 mesh 还是应用层，都只是工程取舍，不是知识盲区。
