# 公网入口 TLS：让「外部 → Ingress → 网关」这一跳也加密

> 本文只讲**入口**这一跳。服务之间的加密与身份见 [`internal-tls.md`](internal-tls.md)；
> 浏览器 → 网关的请求签名见 [`request-signing.md`](request-signing.md)。
> 三者是叠加关系，不是替代关系。

---

## 0. 先说清楚现状与适用场景

当前仓库里这一跳是**刻意关闭**的，不是忘了配：

| 位置 | 现状 | 为什么 |
| :--- | :--- | :--- |
| [k8s/apps/ingress.yaml](../k8s/apps/ingress.yaml) | `tls:` 整段被注释，域名是 `*.localhost` | 启用 TLS 需要真实域名与证书；写死在清单里会让「克隆下来直接部署」失败 |
| [k8s/apps/kustomization.yaml](../k8s/apps/kustomization.yaml) | `ingress.yaml` 被注释 | 入口属于可选资源，控制器不一定已安装 |
| 网关自身 | k8s 里 `TJ_TLS_ENABLED=false`，监听 HTTP | 让 Ingress 终止 TLS，集群内这一段由 Ingress 负责 |

所以本文是一条**上线前要执行的清单**，而不是已经生效的配置。

> **没有公网服务器也能练**：第 6 节给了 kind + 自签证书 + `curl --resolve` 的完整做法，
> 全程离线，能验证证书、SNI、重定向与主机名匹配。区别只在于「浏览器是否信任」，
> 而信任问题（CA 是否公开可验）正是生产与练习的唯一实质差异。

---

## 1. 启用前需要准备什么

1. **一个能改 DNS 的域名**（例如 `api.example.com`、`portal.example.com`）；
2. **一个 Ingress 控制器**（本仓库清单用 `ingressClassName: nginx`，对应 `ingress-nginx`）；
3. **一张覆盖所有域名的证书**（或一个能自动签发证书的机制，见第 2 节）；
4. **80 与 443 端口对外可达**——80 必须留着：Let's Encrypt 的 HTTP-01 校验要靠它，
   而且没有 80 就没法把老用户从 `http://` 跳到 `https://`。

> 小程序端还有一条额外约束：**微信要求请求域名使用受信任的 CA 证书**，
> 自签证书在小程序里直接不可用。也就是说学习环境可以自签，但真机联调必须换成正式证书。

---

## 2. 三条证书路线，按场景选

### 路线 A：cert-manager + Let's Encrypt（推荐，生产标准做法）

```bash
# 1) 安装 cert-manager（版本按官方文档，不要照抄本文）
kubectl apply -f https://github.com/cert-manager/cert-manager/releases/download/v1.16.2/cert-manager.yaml

# 2) 建一个 Let's Encrypt 的 Issuer（生产用 letsencrypt，演练用 letsencrypt-staging 避免被限流）
kubectl apply -f - <<'YAML'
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
            ingressClassName: nginx
YAML
```

然后在 Ingress 上加一条注解，证书会被自动签发并写进指定的 Secret：

```yaml
metadata:
  annotations:
    cert-manager.io/cluster-issuer: letsencrypt
spec:
  tls:
    - hosts: [portal.example.com, admin.example.com, api.example.com, mp-api.example.com]
      secretName: tj-public-tls
```

**演练时务必先用 staging**：Let's Encrypt 对同一域名集的重复签发有频率限制，
调配置时反复重建很容易被限流一整天。

### 路线 B：已有证书（公司采购 / 云厂商签发）

```bash
kubectl -n tj create secret tls tj-public-tls \
  --cert=fullchain.pem --key=privkey.pem
```

- `--cert` 必须是**包含中间证书的完整链**（`fullchain.pem`）。只给叶子证书，
  部分客户端（老 Android、某些 Java 客户端）会验不过；
- 证书的 SAN 必须覆盖 `spec.tls[].hosts` 里的每一个域名，否则 Ingress 控制器会拒绝下发或握手告警；
- 续期后**只需更新 Secret**：ingress-nginx 监听 Secret 变化并热加载，不需要重建 Ingress。

### 路线 C：自签证书（学习 / 内网 / 离线）

```bash
# internal-ca 只用于练习；生产环境这条路的证书不会被任何浏览器信任
openssl req -x509 -newkey rsa:2048 -nodes -days 3650 \
  -keyout tls-ca.key -out tls-ca.crt -subj "/CN=tj-local-ca"

openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out ingress.key
openssl req -new -key ingress.key -out ingress.csr -subj "/CN=api.localhost"
cat > ingress.ext <<'EOF'
subjectAltName=DNS:api.localhost,DNS:portal.localhost,DNS:admin.localhost,DNS:mp-api.localhost
extendedKeyUsage=serverAuth
EOF
openssl x509 -req -in ingress.csr -CA tls-ca.crt -CAkey tls-ca.key -CAcreateserial \
  -out ingress.crt -days 365 -extfile ingress.ext

kubectl -n tj create secret tls tj-public-tls --cert=ingress.crt --key=ingress.key
```

用自签证书时客户端必须显式信任 CA（`curl --cacert tls-ca.crt`），
浏览器则会亮红锁——这是预期行为，不是配置错了。

---

## 3. 启用 Ingress

### 3.1 改域名与 TLS 段

[k8s/apps/ingress.yaml](../k8s/apps/ingress.yaml) 里把四处 `*.localhost` 换成真实域名，
并取消 `spec.tls` 的注释：

```yaml
spec:
  ingressClassName: nginx
  tls:
    - hosts:
        - portal.example.com
        - admin.example.com
        - api.example.com
        - mp-api.example.com
      secretName: tj-public-tls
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

### 3.2 让 Kustomize 收进这份清单

[k8s/apps/kustomization.yaml](../k8s/apps/kustomization.yaml) 里取消
`# - ingress.yaml` 的注释。

### 3.3 部署

```powershell
./k8s/deploy.ps1 -Context kind-tj -IngressClass nginx
```

`deploy.ps1` 会把清单里的 `ingressClassName` 替换成传入的值，所以在集群里装的是
`traefik` 还是 `nginx` 都能用。

---

## 4. 网关那边要不要也开 TLS？

默认**不要**。当前设计是「Ingress 终止 TLS，集群内 Ingress → 网关走 HTTP」，
理由很简单：网关在集群内，这一段不经过外网。

如果威胁模型把集群内网络也算进来（多租户集群、网络策略不完善），可以两边都加密：

```yaml
# k8s/apps/gateway.yaml：去掉 TJ_TLS_ENABLED=false，让它按证书自动启用 HTTPS
- name: TJ_TLS_ENABLED
  value: "true"
```

并在 Ingress 上加一条注解，告诉控制器用 HTTPS 回源：

```yaml
metadata:
  annotations:
    nginx.ingress.kubernetes.io/backend-protocol: "HTTPS"
```

> ⚠️ 两者必须**同时**改。只开网关 TLS 不改注解，控制器会拿 `http://` 去连 443/HTTPS 端口，
> 报错是 `502 Bad Gateway`，而日志里看到的是 "connection reset"，
> 很容易误判成「证书配错了」。
>
> 另外网关的证书来自 `tj-tls-gateway-service` Secret（见
> [`internal-tls.md`](internal-tls.md)），开启后它的入站仍是 `client-auth=none`
> （浏览器拿不到客户端证书），这一点不会因为开了 Ingress TLS 而改变。

---

## 5. 强制 HTTPS 与 HSTS

### 5.1 把 HTTP 跳过去

证书配置好之后，ingress-nginx 默认会对带 `tls` 的 host 开启跳转。
如果集群里全局关过，或者想显式声明：

```yaml
metadata:
  annotations:
    nginx.ingress.kubernetes.io/ssl-redirect: "true"
    nginx.ingress.kubernetes.io/force-ssl-redirect: "true"   # 即使 Ingress 自己没配 TLS 也跳
```

### 5.2 HSTS 只在 HTTPS 上才有意义

应用层已经配置了 `tj.security.headers.hsts-enabled: true`
（见 [shared-spring.yaml](../docker/nacos/shared-spring.yaml)）。但 HSTS 是
**浏览器收到 HTTPS 响应后才记住**的策略——入口还是 HTTP 时这个头等于没设。

真正启用 HTTPS 之后它会开始生效，注意两点：

- **先短后长**：`max-age` 从 300 秒试，确认所有子域都能 HTTPS 再调到一年。
  一旦下发长周期 HSTS，用户浏览器会在有效期内**拒绝**降级到 HTTP，
  回滚时只能等它过期（或换域名）；
- 如果还有子域只支持 HTTP（比如旧后台），HSTS 会把它们一起打死——
  这种情况应先确认 `includeSubDomains` 是否要开。

---

## 6. 没有公网服务器怎么练（kind + 自签）

```powershell
# 1) 用自签证书建 Secret（第 2 节路线 C 的产物）
kubectl -n tj create secret tls tj-public-tls --cert=ingress.crt --key=ingress.key

# 2) 改 hosts（Windows）或加 --resolve（Linux/macOS 更省事）
#    C:\Windows\System32\drivers\etc\hosts
#    127.0.0.1 api.localhost

# 3) 部署
./k8s/deploy.ps1 -Context kind-tj -IngressClass nginx
```

验证（不需要公网，也不需要改 hosts）：

```bash
# 直接连端口 + 指定 SNI 与名称解析
curl -v --cacert tls-ca.crt --resolve api.localhost:443:127.0.0.1 https://api.localhost/actuator/health

# 看证书链与 SAN
openssl s_client -connect 127.0.0.1:443 -servername api.localhost -CAfile tls-ca.crt -brief

# 确认 HTTP 被跳转（-I 只看头）
curl -sI --resolve api.localhost:80:127.0.0.1 http://api.localhost/
```

kind 的入口是 `127.0.0.1:80/443`（`kind` 配置文件里做了端口映射时），
如果没映射，就用 `kubectl -n ingress-nginx port-forward svc/ingress-nginx-controller 8443:443`。

---

## 7. 常见坑（都是实际踩过或必然踩到的）

| 现象 | 原因 | 处理 |
| :--- | :--- | :--- |
| 证书签出来了，浏览器仍报 `NET::ERR_CERT_COMMON_NAME_INVALID` | 证书 SAN 里没有访问用的那个域名（常见于少了 `www`） | 重新签发时把要用的域名全列进 SAN |
| `kubectl get certificate` 一直 `False` | HTTP-01 校验失败：80 端口不通、或域名还没解析到控制器 | 先 `curl http://域名/.well-known/acme-challenge/...` 排查；演练先用 staging |
| 网关开了 TLS 后全站 502 | 漏了 `backend-protocol: HTTPS` | 见第 4 节的成对修改 |
| 浏览器证书选择框弹出来 | 误给网关入站配了 `client-auth=want/need` | 网关入站保持 `none`（见 `internal-tls.md`） |
| 上传大文件失败 | 默认 body 大小被控制器限制 | [ingress.yaml](../k8s/apps/ingress.yaml) 已有 `proxy-body-size: "0"`，换控制器时别丢 |
| 小程序真机报「不在合法域名列表」 | 微信要求受信任 CA + 后台配置 request 合法域名 | 用正式证书，并在微信公众平台登记域名 |
| 前端/`mp-api` 连不上 | 它们的 base URL 还是 `http://` | 改成 `https://`；Node 侧用 `NODE_EXTRA_CA_CERTS` 信任内部 CA（自签时） |
| 证书到期没发现 | 外部证书没有自动监控 | 已内置定时探测，见第 8 节；用 cert-manager 的话还可以看 `Certificate` 的 `status.renewalTime` |
| gRPC 想走同一个入口 | 明文 HTTP/2 与 TLS 的路径不同 | gRPC 需要单独配置（`ssl-passthrough` 或独立的 gRPC 入口），本项目 gRPC 只在集群内，不对外 |

---

## 8. 证书到期自动检查（应用内定时探测）

> ### ⚠️ 覆盖范围：这是**应用内探测**，不是集群级巡检
>
> 它只检查「**配置了 `endpoints` 的那个进程**」里列出的地址。没有开启这一项的服务完全不会探测，
> 所以下面三种情况要分清：
>
> | 你的做法 | 实际覆盖 |
> | :--- | :--- |
> | 只在网关开启 | 只有网关那一个 Pod 会检查；网关滚动更新期间存在检查空窗 |
> | 在某个服务里把所有对外域名都列进 `endpoints` | 覆盖全部域名的到期时间，但依赖那一个服务活着 |
> | **单独部署一个只开这一项的巡检服务** | 与业务解耦，生产推荐 |
>
> 也就是说：**它不会因为你"上线了入口 TLS"就自动开始检查所有入口**，
> 端点列表必须自己维护，和 Ingress 里的 `spec.tls[].hosts` 保持一致——
> 新增域名时忘了加，就会出现"某个域名证书过期了但没有任何告警"。

内部证书有 `TlsCertificateMonitor` 读文件；**入口证书拿不到文件**（在 Ingress 的 Secret 里），
所以这一项是「真的去连一次，看服务端出示了哪张证书」：

- 每 6 小时（可配）连一次配置里的端点，读出证书的 `notAfter`；
- 剩余天数低于阈值（默认 30 天）打 **WARN**，已过期打 **ERROR**，连不上打 WARN 并注明原因；
- 结果写进指标 `tls_public_certificate_remaining_days{endpoint="…"}`，可以直接配 Prometheus 告警；
- `GET /actuator/tls-public?refresh=true` 可随时手动刷新查看。

**为什么不读 Secret**：即使读到了，也只能证明"Secret 里是这张"，证明不了"客户端实际收到的是这张"。
生产里最常见的故障恰恰是两者不一致——Secret 换了但控制器没热加载、域名解析到了另一套环境、
或者续期后 Ingress 还引用旧 Secret 名字。直接握手能一次覆盖这三种情况。
另外它**不校验信任链**（自签证书也要能测），只管到期时间。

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
      warn-before-days: 30      # 低于这个天数告警
      check-interval: 6h        # 探测间隔
      timeout: 5s               # 连接 + 握手超时
```

也可以用环境变量（Nacos 里的占位符已经接好了）：

```yaml
TJ_PUBLIC_TLS_ENABLED: "true"
TJ_PUBLIC_TLS_ENDPOINTS: "api.example.com:443,portal.example.com:443"
TJ_PUBLIC_TLS_WARN_DAYS: "30"
```

### 8.2 集群内探测要不要走公网？

多数集群的 NetworkPolicy 不允许业务 Pod 访问外网，`api.example.com:443` 可能连不通。
这时用 **SNI 覆盖**写法，直连 Ingress 控制器但用真实域名做 SNI：

```
ingress-nginx-controller.ingress-nginx.svc:443@api.example.com
```

前半段是**连接地址**，`@` 后面是**SNI 主机名**。不带 SNI 的话，多域名控制器会回默认证书——
于是检查"通过"了，但客户端看到的其实是另一张证书，这正是这类检查最该避免的假阴性。

### 8.3 看结果

```bash
# 需要临时暴露端点（默认只暴露 health）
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

日志里每次探测也会留一行（OK 是 INFO，快到期是 WARN，过期是 ERROR），
本项目的日志进 Graylog，可以直接按 `PublicTlsCertificateMonitor` 做告警。

### 8.4 边界

- **探测在业务进程里跑**：不引入额外组件，代价是它只覆盖配置了端点的那一个实例；
  想覆盖全部入口，可以单独部署一个「巡检」服务只开这一项。
- **不做自动续期**：续期仍由 cert-manager 或人工完成，这里只负责"提前喊一声"。
  自动续期 + 自动监控同时存在时，监控的 WARN 反而能暴露"续期失败了"。
- **不检查证书链与主机名**：那些由客户端负责；这里只回答"还有几天过期"。
- 探测本身会产生一次 TLS 握手，6 小时一次，对入口流量可以忽略。

---

## 9. 验证检查清单

- [ ] `kubectl -n tj get ingress tj-public` 里 `ADDRESS` 已分配；
- [ ] `curl -vI https://api.example.com/actuator/health` 返回 200，证书链完整、主机名匹配；
- [ ] `curl -I http://api.example.com/` 返回 301/308 且指向 https；
- [ ] `openssl s_client -connect ... -servername ... -brief` 里 `Verification: OK`；
- [ ] 证书 SAN 覆盖所有对外域名（含 `mp-api` 域名）；
- [ ] 业务接口经入口可正常调用（登录、课程列表各一条即可）；
- [ ] Pod 的探针仍然走管理端口，未受影响（`kubectl -n tj get pods` 全 Ready）；
- [ ] 记录证书到期时间与续期方式（cert-manager 自动 / 手工更新 Secret）；
- [ ] 确认第 8 节的定时检查已启用、`endpoints` 与 `spec.tls[].hosts` **完全一致**，
      并且指标/日志里能看到每一个域名的剩余天数（少一个域名就是一个监控盲区）；
- [ ] 回滚路径确认：删掉 `tls` 段或把 `-IngressClass` 去掉即可回到 HTTP（在 HSTS 还没下发长周期之前）。

---

## 10. 回滚

```powershell
# 只回滚入口加密：把 ingress.yaml 的 tls 段注释回去，重新部署
./k8s/deploy.ps1 -Context kind-tj -IngressClass nginx
```

注意：已经下发过长周期 HSTS 的客户端不会立刻允许降级——
回滚前先确认 `hsts-max-age-seconds` 是不是已经调大过。
