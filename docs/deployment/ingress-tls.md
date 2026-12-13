# 入口 TLS：HTTPS、TLS 与 mTLS

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：入口单向 HTTPS 的启用步骤、演练与回滚；仓库当前默认只提供 HTTP。

> 本文先讲清 **HTTPS / TLS / mTLS 三者的关系**，再给本项目的落地方案：只做入口单向 HTTPS。
>
> **现状说明（2026-12-13）**：仓库当前不启用入口 TLS——没有可用的服务器与真实域名，入口清单只提供 HTTP。本文作为教学与演练参考保留，等具备域名和证书后再按步骤启用。
>
> 证书内部细节（信任链、签发流程、PEM 文件）见 [`request-signing.md`](../security/request-signing.md) §9；
> 算法选型（RSA/EC）见 [`crypto-algorithms.md`](../security/crypto-algorithms.md)；
> 内部 mTLS 为什么被删、删除边界见 [`security-hardening.md`](../security/security-hardening.md#0-当前部署边界)。

---

## 0. 先记住一句话

**HTTPS = HTTP + TLS；TLS 是一个协议；mTLS 是 TLS 打开"双向验证"的那一档配置。**

| 名字 | 是什么 | 一句话 |
| :--- | :--- | :--- |
| HTTP | 应用层协议 | 明文传输，谁都能读、能改 |
| TLS | 安全传输协议 | 握手时验证服务器、协商密钥，之后全程加密 |
| HTTPS | HTTP over TLS | 浏览器里最常见的形态：**只验证服务器** |
| mTLS | TLS 的**双向认证**模式 | 客户端也出示证书，服务器也验客户端 |

画成图：

```text
HTTP ──套上──> TLS ──默认只验服务器──> HTTPS（浏览器场景）
                 └──打开双向认证─────> mTLS（服务↔服务、设备↔网关）
```

### 0.1 单向 vs 双向：区别只在"客户端出不出示证书"

| | 谁出示证书 | 谁验证谁 | 典型场景 | 本项目 |
| :--- | :--- | :--- | :--- | :--- |
| **单向 TLS（HTTPS）** | 只有服务器 | 客户端验服务器 | 浏览器 → 网站 | ✅ 入口用这个 |
| **mTLS** | 双方都出示 | 双方互验 | 服务 ↔ 服务、设备 ↔ 网关 | ❌ 2026-11 已删除，不恢复 |

### 0.2 三个常见误解

1. **HTTPS 不是独立协议**，只是 HTTP 跑在 TLS 上；所以"上 HTTPS"= 给入口配 TLS。
2. **证书不负责加密**：证书是身份；加密靠握手协商出的会话密钥。
3. **mTLS 不是另一种协议**，只是 TLS 多要一张客户端证书；协议流程、握手、加密都一样。

---

## 1. 本项目怎么用（2026-12-07 定稿）

**只做入口单向 HTTPS。** 具体：

- 浏览器 → ingress 这一段**终止 TLS**；**ingress → 网关仍是集群内 HTTP**（不经过外网）；
- 网关自身**不开 TLS**（TLS 能力已随 2026-11 内部 mTLS 一起删除）；
- 不给业务服务签内部证书，不重建 CA / CRL / OCSP；
- 小程序端**不要用自签证书**（微信只认受信任 CA）；
- 应用层身份由 **DPoP 请求签名**负责（见 `../security/request-signing.md`），与 TLS 互不替代。

| 位置 | 现状 | 为什么 |
| :--- | :--- | :--- |
| [k8s/apps/ingress.yaml](../../k8s/apps/ingress.yaml) | 仓库默认只提供 HTTP，不带 `spec.tls` | 演练时按 §6 自签并创建 Secret；生产需要真实域名与受信任证书，避免"克隆即部署"依赖证书 |
| [k8s/apps/kustomization.yaml](../../k8s/apps/kustomization.yaml) | `ingress.yaml` 被注释 | 入口属于可选资源，控制器不一定已装 |
| 网关 | 监听 HTTP | Ingress 终止外部 TLS 后，集群内这一跳不经过外网 |
| docker compose | 无 TLS 终结，纯 HTTP | 练习环境；需要时见 §7 的 Caddy 方案 |
| 内部服务间 | 无 mTLS | 2026-11 删除；需要东西向加密应上 Service Mesh |

### 为什么不做 mTLS（2026-11 的删除是对的）

- 内部 PKI 的全部开销（签发、吊销、信任分发、过期治理）换来的是"防内网嗅探"；
- 浏览器端本来只能单向；
- 应用层身份已经被 DPoP 拿到；
- 真要东西向加密，Service Mesh 内置的 CA + sidecar 更合适。

**重新评估的触发条件**：引入第三方系统、多租户、合规要求东西向加密、接入 Service Mesh。

---

## 2. TLS 到底在做什么（够用版）

### 2.1 握手三步

1. **ClientHello**：客户端说"我要访问 `api.example.com`（SNI）、支持这些算法"；
2. **ServerHello + 证书链**：服务器挑算法、递上证书链（叶 → 中间 → 根，根通常不发）；
3. **验证 + 密钥协商**：客户端验链（根是否可信）、验 SAN / 有效期 / 用途，然后双方协商会话密钥；
   之后全程加密。TLS 1.3 里服务器还会用私钥签一次握手消息（CertificateVerify），证明"证书是我的"。

### 2.2 证书里装什么

| 字段 | 作用 |
| :--- | :--- |
| Subject / SAN | 证书属于谁；**SAN 才是浏览器校验的域名列表**，CN 已过时 |
| SubjectPublicKey | 证书持有者的公钥（服务器私钥签名用它验） |
| 有效期 | 过期即不被信任，续期是运维责任 |
| Issuer + 签名 | 谁签的、签名值；由签发者的公钥验证 |
| EKU | 允许的用途，如 `serverAuth`（浏览器只认这个） |
| basicConstraints | 是否是 CA；叶证书必须是 `CA:false` |

证书内部细节（信任链、签发流程、PEM）见 [`request-signing.md`](../security/request-signing.md) §9。

### 2.3 信任链：谁签的、凭什么信

- **根 CA** 预装在信任库（浏览器 / Windows 证书存储）；**中间 CA** 由根签；**叶证书**由中间签。
- 客户端只信根：链能回到根、根在信任库、SAN 匹配 —— 才认。
- **公网 CA**（Let's Encrypt / 商业 CA）：根预装在全世界浏览器里；
  **自签**（自己当 CA）：只有"你把根导进自己的信任库"时才有效，仅适合练习/内网。
- 服务之间**不能互相签**：谁给谁背书说不清，任何一台被攻破都能伪造证书。

---

## 3. 三条证书路线，按场景选

### 路线 A：cert-manager + Let's Encrypt（生产标准，推荐）

```yaml
# 1) 装 cert-manager（版本按官方文档，不要照抄）
#    kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.16.2/cert-manager.yaml

# 2) 建一个 Let's Encrypt 的 Issuer（生产用 letsencrypt，演练用 letsencrypt-staging 避免被限流）
apiVersion: cert-manager.io/v1
kind: ClusterIssuer
metadata:
  name: letsencrypt
spec:
  acme:
    server: https://acme-v02.api.letsencrypt.org/directory
    email: you@example.com            # 过期提醒会发到这里
    privateKeySecretRef:
      name: letsencrypt-account-key
    solvers:
      - http01:
          ingress:
            class: nginx
```

然后给 Ingress 加两行注解，cert-manager 会自动签发、续期，并生成 Ingress 引用的 Secret（下面示例名 `tls-secret`，按实际替换）：

```yaml
metadata:
  annotations:
    cert-manager.io/cluster-issuer: letsencrypt
spec:
  tls:
    - hosts: [api.example.com]
      secretName: tls-secret
```

> 演练先用 `letsencrypt-staging`，否则反复失败会触发 Let's Encrypt 的限流。HTTP-01 校验需要 **80 端口对公网可达**。

### 路线 B：已有证书（公司采购 / 云厂商 / 内网 CA 签发）

1. 拿到 **fullchain.pem**（叶 + 中间）和私钥；
2. 核对 SAN / 有效期 / 私钥匹配（`openssl x509 -noout -subject -dates -ext subjectAltName`）；
3. 建 Secret：

```bash
kubectl -n tj create secret tls tls-secret \
  --cert=fullchain.pem --key=private.key
```

### 路线 C：自签（学习 / 内网 / 离线，**小程序不可用**）

```bash
# 1) 自建 CA（10 年）
openssl req -x509 -newkey rsa:3072 -nodes -days 3650 \
  -keyout tls-ca.key -out tls-ca.crt -subj "/CN=tj-local-ca"

# 2) 服务端证书（SAN 覆盖所有访问域名；key 用 EC 也行，见 ../security/crypto-algorithms.md）
cat > san.cnf <<'EOF'
[alt_names]
DNS.1=api.localhost
DNS.2=portal.localhost
DNS.3=admin.localhost
DNS.4=mp-api.localhost
EOF
openssl req -newkey rsa:2048 -nodes -keyout ingress.key -out ingress.csr \
  -subj "/CN=api.localhost"
openssl x509 -req -in ingress.csr -CA tls-ca.crt -CAkey tls-ca.key \
  -CAcreateserial -days 825 -out ingress.crt -extfile san.cnf
```

自签只在"你自己信任自己"时有效：浏览器要导入 `tls-ca.crt`（下节）；**微信小程序直接不认自签**。

---

## 4. 启用入口 HTTPS（kind 与生产通用）

### 4.1 `ingress.yaml`：域名 + `tls` 段

把 `api/portal/admin/mp-api.localhost` 换成真实域名；仓库默认清单不带 `spec.tls`，按本节加上 `tls` 段并指向你的 Secret：

```yaml
spec:
  ingressClassName: nginx
  tls:
    - hosts:
        - portal.example.com
        - admin.example.com
        - api.example.com
        - mp-api.example.com
      secretName: tls-secret
  rules:
    - host: api.example.com
      http:
        paths:
          - path: /
            pathType: Prefix
            backend:
              service:
                name: gateway-service
                port:
                  number: 10010
```

### 4.2 让 Kustomize 收进这份清单

`k8s/apps/kustomization.yaml` 里取消 `# - ingress.yaml` 的注释。

### 4.3 部署

```powershell
./k8s/deploy.ps1 -Context kind-tj -IngressClass nginx
```

`deploy.ps1` 会把清单里的 `ingressClassName` 替换成传入的值，所以集群里装的是 `traefik` 还是 `nginx` 都能用。

### 4.4 客户端侧：hosts、信任 CA、验证

**本地练习**先把域名指到本机（生产跳过）：

```text
# C:\Windows\System32\drivers\etc\hosts
127.0.0.1 api.localhost
127.0.0.1 portal.localhost
127.0.0.1 admin.localhost
```

把自签 CA 导入信任库（Chrome/Edge 用系统库）：

```powershell
Import-Certificate -FilePath .\tls-ca.crt -CertStoreLocation Cert:\LocalMachine\Root
```

Firefox 用自己的证书库，需单独导入 `tls-ca.crt`。

不依赖系统信任库的直接验证：

```bash
# 指定 CA 文件 + 指定解析目标
curl -v --cacert tls-ca.crt --resolve api.localhost:443:127.0.0.1 \
  https://api.localhost/actuator/health

# 看证书链与 SAN
openssl s_client -connect 127.0.0.1:443 -servername api.localhost \
  -CAfile tls-ca.crt -brief
```

### 4.5 前端与网关配套（最容易漏）

- **前端构建参数要改成 https 并重新构建**（Vite 的 `VITE_*` 是烤进产物的，不是运行时变量）：
  `VITE_API_HOST=https://api.localhost`、`VITE_SITE_URL=https://portal.localhost`；
- **网关 CORS 白名单**加 `https://portal.localhost`、`https://admin.localhost`
  （Nacos `gateway-service.yaml` 的 `allowed-origins`）；
- **refresh cookie** 若配了 `SameSite=None`，必须同时 `Secure`；开 HTTPS 后正好可以收紧；
- **小程序**必须换成受信任 CA 的正式证书，并在微信公众平台登记合法域名。

### 4.6 kind 特有：端口映射

kind 集群创建时如果没有 `extraPortMappings` 把宿主 **80/443** 映射进容器，本地 `https://api.localhost` 到不了 ingress：

```yaml
# kind 集群配置片段（创建时就要有）
nodes:
  - role: control-plane
    extraPortMappings:
      - containerPort: 80
        hostPort: 80
      - containerPort: 443
        hostPort: 443
```

没有映射的两个选择：重建集群（学习环境可接受），或临时
`kubectl -n ingress-nginx port-forward svc/ingress-nginx-controller 8443:443`
（端口会进 URL、跳转很别扭，不推荐长期用）。

### 4.7 验证清单

- [ ] `kubectl -n tj get ingress tj-public` 的 `ADDRESS` 已分配；
- [ ] `curl -vI https://api.example.com/actuator/health` 返回 200，证书链完整、主机名匹配；
- [ ] `curl -I http://api.example.com/` 返回 301/308 且指向 https；
- [ ] `openssl s_client ... -brief` 里 `Verification: OK`；
- [ ] 证书 SAN 覆盖所有对外域名（含 `mp-api`）；
- [ ] 业务接口经入口可正常调用（登录、课程列表各一条）；
- [ ] Pod 探针仍走管理端口，`kubectl -n tj get pods` 全 Ready；
- [ ] 已记录证书到期时间与续期方式（cert-manager 自动 / 手工更新 Secret）；
- [ ] §8 的定时检查已启用，`endpoints` 与 `spec.tls[].hosts` **完全一致**。

---

## 5. 强制 HTTPS 与 HSTS

### 5.1 把 HTTP 跳过去

ingress-nginx 对带 `tls` 的 host 默认跳转；想显式声明：

```yaml
metadata:
  annotations:
    nginx.ingress.kubernetes.io/ssl-redirect: "true"
    nginx.ingress.kubernetes.io/force-ssl-redirect: "true"   # 即使 Ingress 自己没配 TLS 也跳
```

### 5.2 HSTS 先短后长

应用已配 `tj.security.headers.hsts-enabled: true`（见 `docker/nacos/shared-spring.yaml`）。
HSTS 是**浏览器收到 HTTPS 响应后才记住**的策略，入口还是 HTTP 时等于没设。

真正启用后注意两点：

- **先短后长**：`max-age` 从 300 秒试，确认所有子域都能 HTTPS 再调到一年。
  一旦下发长周期 HSTS，用户浏览器在有效期内**拒绝**降级到 HTTP，回滚只能等它过期（或换域名）；
- 还有子域只支持 HTTP 时，`includeSubDomains` 会把它们一起打死——先确认是否要开。

---

## 6. 常见坑（都是实际踩过或必然踩到的）

| 现象 | 原因 | 处理 |
| :--- | :--- | :--- |
| 浏览器报 `NET::ERR_CERT_COMMON_NAME_INVALID` | 证书 SAN 里没有访问用的域名（常见于少了 `www`） | 重新签发时把要用的域名全列进 SAN |
| `kubectl get certificate` 一直 `False` | HTTP-01 校验失败：80 端口不通、或域名没解析到控制器 | 先 `curl http://域名/.well-known/acme-challenge/...` 排查；演练用 staging |
| Ingress 转发到网关返回 502 | 入口配置把上游协议改成了 HTTPS | 上游协议设为 HTTP |
| 上传大文件失败 | 默认 body 大小被控制器限制 | `ingress.yaml` 已有 `proxy-body-size: "0"`，换控制器时别丢 |
| 小程序真机报「不在合法域名列表」 | 微信要求受信任 CA + 后台配置 request 合法域名 | 用正式证书，并在微信公众平台登记域名 |
| 启用 HTTPS 后页面白屏 | 前端仍用旧入口地址或 http 构建产物 | 改构建参数并重新构建；集群内 BFF 走 Service DNS |
| 证书到期没发现 | 外部证书没有自动监控 | 已内置定时探测（§8）；用 cert-manager 还可看 `Certificate.status.renewalTime` |
| gRPC 走同一入口失败 | 明文 HTTP/2 与 TLS 的路径不同 | gRPC 需单独配置或独立入口；本项目 gRPC 只在集群内 |

---

## 7. 本地纯 compose（Caddy 终结，练习用）

> 仅适用于**纯 compose 环境**；用 kind 的走 §4.6，不要用本节。

compose 默认是纯 HTTP。想在本地先看到绿锁，可以在前面加一个 **Caddy** 容器做 TLS 终结，不碰业务代码：

```yaml
# compose 片段（示意）
services:
  caddy:
    image: caddy:2
    ports:
      - "443:443"
    volumes:
      - ./Caddyfile:/etc/caddy/Caddyfile:ro
```

```text
# Caddyfile
{
  local_certs
}
portal.localhost, admin.localhost {
  tls internal
  reverse_proxy host.docker.internal:5174    # 前端 dev server
}
api.localhost {
  tls internal
  reverse_proxy host.docker.internal:10010   # 网关
}
```

要点：

- `tls internal` 让 Caddy 自建本地 CA；在宿主机执行一次 `caddy trust` 把根证书装进系统信任库（Firefox 用自己的库，可能仍需手动导入）；
- 访问前把三个域名指到 `127.0.0.1`（hosts）；
- 前端参数改成 `https://api.localhost` 等并重新构建；网关 CORS 白名单加 https；
- refresh cookie 若 `SameSite=None` 必须 `Secure`；
- 这是练习路线；生产按路线 A/B 上真实证书。

---

## 8. 证书到期自动检查（应用内定时探测）

> ### ⚠️ 覆盖范围：这是**应用内探测**，不是集群级巡检
>
> 它只检查「**配置了 `endpoints` 的那个进程**」里列出的地址，没开这一项的服务完全不探测。
>
> | 你的做法 | 实际覆盖 |
> | :--- | :--- |
> | 只在网关开启 | 只有网关那一个 Pod 会检查；滚动更新期间存在空窗 |
> | 在某个服务里把所有对外域名都列进 `endpoints` | 覆盖全部域名，但依赖那一个服务活着 |
> | **单独部署一个只开这一项的巡检服务** | 与业务解耦，生产推荐 |
>
> **它不会因为"上线了入口 TLS"就自动检查所有入口**：端点列表要自己维护，和
> Ingress 的 `spec.tls[].hosts` 保持一致——新增域名忘了加，就是监控盲区。

内部证书有 `TlsCertificateMonitor` 读文件；**入口证书拿不到文件**（在 Ingress 的 Secret 里），
所以这一项是「真的连一次，看服务端出示了哪张证书」：

- 每 6 小时（可配）连一次端点，读出证书的 `notAfter`；
- 剩余天数低于阈值（默认 30 天）打 **WARN**，已过期打 **ERROR**，连不上打 WARN 并注明原因；
- 结果写进指标 `tls_public_certificate_remaining_days{endpoint="…"}`，可配 Prometheus 告警；
- `GET /actuator/tls-public?refresh=true` 可随时手动刷新。

**为什么不读 Secret**：读到了也只能证明"Secret 里是这张"，证明不了"客户端实际收到的是这张"。
生产最常见的故障恰恰是两者不一致——Secret 换了但控制器没热加载、域名解析到另一套环境、
或续期后 Ingress 还引用旧 Secret。直接握手能一次覆盖这三种情况；它**不校验信任链**（自签也要能测）。

### 8.1 配置

默认关闭。启用方式（放在某个业务服务或专门的巡检服务里）：

```yaml
tj:
  security:
    public-tls:
      enabled: true
      endpoints:
        - api.example.com:443
        - portal.example.com:443
      warn-before-days: 30
      check-interval: 6h
      timeout: 5s
```

也可以用环境变量：`TJ_PUBLIC_TLS_ENABLED`、`TJ_PUBLIC_TLS_ENDPOINTS`（逗号分隔）、`TJ_PUBLIC_TLS_WARN_DAYS`。

### 8.2 集群内探测走不通公网时：SNI 覆盖

多数集群的 NetworkPolicy 不允许业务 Pod 访问外网，`api.example.com:443` 可能连不通。
这时用 **SNI 覆盖**写法，直连 Ingress 控制器但用真实域名做 SNI：

```text
ingress-nginx-controller.ingress-nginx.svc:443@api.example.com
```

前半段是**连接地址**，`@` 后面是 **SNI 主机名**。不带 SNI 时多域名控制器会回默认证书——
检查"通过"了，但客户端看到的其实是另一张证书，这是这类检查最该避免的假阴性。

### 8.3 看结果

```bash
# 需要临时暴露（默认只暴露 health）
#   management.endpoints.web.exposure.include: health,tls-public
kubectl -n tj port-forward svc/gateway-service 9001:9001
curl -s http://127.0.0.1:9001/actuator/tls-public | jq
```

```json
{
  "checkedAt": "2026-11-24T08:40:00Z",
  "endpoints": [
    { "endpoint": "api.example.com:443", "subject": "CN=api.example.com",
      "notAfter": "2027-02-22T10:00:00Z", "status": "OK", "daysRemaining": 90, "error": null }
  ]
}
```

日志里每次探测留一行（OK 是 INFO，快到期 WARN，过期 ERROR），进 Graylog 可按 `PublicTlsCertificateMonitor` 告警。

### 8.4 边界

- **探测在业务进程里跑**：不引入额外组件，代价是只覆盖配置了端点的那一个实例；
- **不做自动续期**：续期仍由 cert-manager 或人工完成，这里只负责"提前喊一声"；
- **不检查证书链与主机名**：那些由客户端负责，这里只回答"还有几天过期"；
- 探测本身产生一次 TLS 握手，6 小时一次，可以忽略。

---

## 9. 回滚

```powershell
# 只回滚入口加密：把 ingress.yaml 的 tls 段注释回去，重新部署
./k8s/deploy.ps1 -Context kind-tj -IngressClass nginx
```

注意：已下发长周期 HSTS 的客户端不会立刻允许降级——回滚前先确认 `hsts-max-age-seconds` 没有调大过。
