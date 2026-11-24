# 数据面加密：MySQL / Redis / RabbitMQ / Elasticsearch / Nacos

> 「链路加密」分三层：
> **服务之间**（HTTP / gRPC）见 [`internal-tls.md`](internal-tls.md)；
> **服务与中间件之间**（本文）；
> **公网入口**见 [`ingress-tls.md`](ingress-tls.md)。

---

## 0. 结论：两个档位，一个开关，都实测过

| 档位 | 怎么开 | 中间件要求 | 验证 |
| :--- | :--- | :--- | :--- |
| **默认（推荐日常 / k8s）** | 什么都不用设 | 明文中间件即可 | ✅ `rabbit` 连接 `ssl=false`、Redis 明文、health 全 UP |
| **全数据面加密（演练 / 生产加固）** | `TJ_DATA_PLANE_TLS=true` | 中间件必须已配 TLS | ✅ `rabbit` 连接 `ssl=true / tlsv1.3`、Redis TLS、ES HTTPS+认证、health 全 UP |

为什么默认不是全加密：**数据面的 TLS 需要中间件先具备 TLS**。
把"默认全加密"写进配置，任何少配一个 TLS 中间件的环境都会起不来（k8s 清单里 Redis/RabbitMQ/ES 目前就是明文）。
所以默认保持明文、保证能跑；要全加密时用**一个开关**切过去，而不是在每个服务里散着改。

MySQL 是例外：8.x 服务端自带自签证书，客户端强制加密**不需要任何额外材料**，所以它无条件默认开。

| 组件 | 默认 | 全加密档 | 验证状态 |
| :--- | :--- | :--- | :--- |
| MySQL | TLS（`sslMode=REQUIRED`） | 同左 | ✅ `Ssl_accepts` 随启动增长（0→100+） |
| Redis | 明文 | TLS（`bundle=internal`） | ✅ 6380 只监听 TLS；服务经 TLS 连上 |
| RabbitMQ | 明文 | TLS（`bundle=internal`） | ✅ 连接属性 `ssl=true / tlsv1.3 / aes_256_gcm` |
| Elasticsearch | 明文 | HTTPS + 基本认证（`bundle=internal`） | ✅ 应用查询 ES 返回 200 |
| Nacos 8848/9848 | 明文（只有 token 鉴权） | **做不到**，见第 6 节 | ⬜ 社区版限制 |

---

## 1. 开关怎么生效（有一个坑必须知道）

开关本身是普通占位符：

```yaml
# shared-redis.yaml
spring.data.redis.ssl.enabled: ${TJ_REDIS_SSL_ENABLED:${TJ_DATA_PLANE_TLS:false}}
# shared-rabbitmq.yaml
spring.rabbitmq.ssl.enabled: ${TJ_RABBITMQ_SSL_ENABLED:${TJ_DATA_PLANE_TLS:false}}
```

但**只关 enabled 是不够的**：

> ⚠️ `spring.rabbitmq.ssl.bundle` 这个键**一旦存在**，Spring AMQP 就会直接按 TLS 建连接，
> 即使 `ssl.enabled=false` 也关不掉。实测：显式传 `--spring.rabbitmq.ssl.enabled=false`
> 仍然连成了 `ssl=true / tlsv1.3`。
>
> 所以 bundle **不能**静态写在 yaml 里。它由 `InternalTlsEnvironmentPostProcessor`
> 在启动时按开关注入：
>
> | 开关 | 注入的键 |
> | :--- | :--- |
> | `TJ_DATA_PLANE_TLS=true` | `spring.data.redis.ssl.bundle`、`spring.rabbitmq.ssl.bundle`、`spring.elasticsearch.ssl.bundle` |
> | 单项 `TJ_REDIS_SSL_ENABLED` / `TJ_RABBITMQ_SSL_ENABLED` | 只注入对应的那一个 |
> | 都没开 | 一个都不注入 → 真正的明文档 |

---

## 1.5 证书从哪来

所有中间件证书都由 [`docker/tls/gen-internal-pki.ps1`](../docker/tls/gen-internal-pki.ps1) **一起生成**：

```powershell
./docker/tls/gen-internal-pki.ps1              # 生成/补齐 18 张（15 个 Java 服务 + redis / rabbitmq / elasticsearch）
./docker/tls/gen-internal-pki.ps1 -CheckExpiry # 统一查到期（CI 可用来做告警）
```

- 文件名就是 `<名字>.crt` / `<名字>.key`，本地容器把 `docker/tls` 挂到 `/tls`，k8s 挂到 `/app/keys`；
- 自检会逐张验证：链、SAN（服务名 + localhost + 127.0.0.1）、EKU（serverAuth + clientAuth）、密钥是 PKCS#8；
- redis / rabbitmq 用 EC P-256；elasticsearch 用 RSA-2048（ES 对 EC 私钥支持不够稳妥，见脚本注释）。

---

## 2. MySQL（无条件默认开启）

13 个服务的 JDBC URL：

```text
jdbc:mysql://.../tj_xxx?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&sslMode=REQUIRED&allowPublicKeyRetrieval=true
```

- `sslMode=REQUIRED`：必须加密，服务端不支持 TLS 就直接失败；
- 不需要分发 CA —— 这是它能默认开的原因；
- **不要用 `PREFERRED`**：服务端支持就静默加密、不支持就静默明文，排查时看不出来。

升级到 `VERIFY_CA`（校验证书）：导出 MySQL 的 `ca.pem` → `keytool -importcert` 成
`mysql-truststore.p12` → URL 加 `sslMode=VERIFY_CA&trustCertificateKeyStoreUrl=...`。
代价是"没有 truststore 的环境"连不上，所以不宜作默认。

---

## 3. Redis（全加密档）

服务端只留 TLS 监听：

```bash
docker run -d --name tj-redis-tls -p 6379:6379 -v ${PWD}/docker/tls:/tls:ro redis:7-alpine \
  redis-server --port 0 --tls-port 6379 \
    --tls-cert-file /tls/redis.crt --tls-key-file /tls/redis.key \
    --tls-ca-cert-file /tls/internal-ca.crt --tls-auth-clients no
```

- 证书 SAN 必须覆盖客户端连接用的主机名/IP；
- `--tls-auth-clients no` 只加密、不要求客户端证书（要双向认证改 `yes`）；
- 本机 6379 被一个明文 Redis 占着，所以本地演练用 **6380** + `--TJ_REDIS_PORT=6380`；
  生产里 TLS 与明文共用 6379，不需要改端口。

---

## 4. RabbitMQ（全加密档）

配置见 [`docker/rabbitmq/rabbitmq.conf`](../docker/rabbitmq/rabbitmq.conf)：

- `listeners.tcp = none`、`listeners.ssl.default = 5672` —— AMQP 只走 TLS，且仍在标准端口，
  这样应用侧只需要"打开开关"，不用同时改端口；
- 管理台只发布 TLS 端口 15671（明文 15672 无法用配置关掉，所以不要 publish 出去）。

```bash
docker run -d --name tj-rabbitmq-tls -p 5672:5672 -p 15671:15671 \
  -e RABBITMQ_DEFAULT_USER=admin -e RABBITMQ_DEFAULT_PASS=admin123 \
  -v ${PWD}/docker/rabbitmq/rabbitmq.conf:/etc/rabbitmq/conf.d/10-tls.conf:ro \
  -v ${PWD}/docker/tls:/tls:ro rabbitmq:4-management
```

验证：`rabbitmqctl -q list_connections ssl ssl_protocol ssl_cipher` → `true tlsv1.3 aes_256_gcm`。

---

## 5. Elasticsearch（全加密档）

服务端开 xpack 安全 + HTTP/transport 两层 TLS，证书由内部 CA 签发
（SAN 要含 `127.0.0.1` / `localhost` / `tj-elasticsearch`）。完整命令见
[`docker/tls/README.md`](../docker/tls/README.md) 与本文件历史版本；关键是四个 env：
`xpack.security.enabled`、`xpack.security.http.ssl.*`、`xpack.security.transport.ssl.*`。

客户端：

```yaml
spring:
  elasticsearch:
    uris: ${TJ_ELASTICSEARCH_URIS:http://127.0.0.1:9200}
    username: ${TJ_ELASTICSEARCH_USERNAME:elastic}
    password: ${TJ_ELASTICSEARCH_PASSWORD:}
```

全加密档启动时加：`--TJ_ELASTICSEARCH_URIS=https://127.0.0.1:9200 --TJ_ELASTICSEARCH_PASSWORD=***`。

> ### ⚠️ 必须改代码的坑（已修）
>
> `tj-search` 的 `ElasticsearchConfig` 是自己 `new` 的 `RestClient`，不走 Spring Boot 自动配置，
> 所以 `spring.elasticsearch.ssl.bundle` 对它**完全不生效** —— 配了仍然用 JVM 默认信任库，
> 报 `PKIX path building failed`，看着像证书配错，实际是"这个属性没人读"。
>
> 现在 `ElasticsearchConfig` 显式从 `SslBundles` 取 bundle 设置 `SSLContext`，
> 并用 `spring.elasticsearch.username/password` 注入基本认证；
> 节点是 https 却没配 bundle 时**启动失败**，不静默降级。启动日志会写明
> `TLS=开启（bundle=internal），认证=开启（用户=elastic）`。

---

## 6. Nacos（8848/9848）：社区版做不到，别假装做到了

**结论：自建的社区版 Nacos 3.1.1 没有可用的服务端 TLS 开关来加密客户端链路。**

- 客户端确实有 TLS 参数（`nacos.remote.client.rpc.tls.enable` 等），但它们对接的是
  **托管版（MSE）**的 `TLSEnabled` 能力，社区版服务端没有那个开关；
- 社区版能配的只有鉴权 + 网络隔离，8848/9848 本身仍是明文。

正确出路二选一：

1. **托管 Nacos**（云 MSE）：直接开 TLS；
2. **自建 + 前置 mTLS 代理**（Envoy/NGINX）：代理对客户端做 TLS，代理到 Nacos 走回环。
   k8s 里 Nacos 已有 Envoy 容器（目前只用作 initContainer 探活），可以扩成这个代理。

在此之前，这一跳的保护只有**内网隔离 + token 鉴权 + 不暴露公网**——如实登记，不在架构图上画成"全加密"。

---

## 7. 验证记录

| 档位 | 证据 |
| :--- | :--- |
| **默认（明文数据面）** | user-service 启动成功；`rabbit` 连接 `ssl=false`；Redis 明文 6379 UP；MySQL `Ssl_accepts` 持续增长；`/actuator/health` = **UP** |
| **全数据面加密** | `TJ_DATA_PLANE_TLS=true` 启动 search-service：`rabbit` 连接 `ssl=true / tlsv1.3 / aes_256_gcm`；Redis 6380（TLS-only）UP；ES 客户端日志 `TLS=开启（bundle=internal），认证=开启`；经 mTLS 调 `/v2/courses/portal` 返回 `{"list":[],"pages":0,"total":0}`；health = **UP** |

> 顺带记两个实用细节：
> - ES 起初报 `index_not_found_exception`，那不是 TLS 问题——恰恰证明请求已带证书到达 ES，建好索引即 200；
> - RabbitMQ 的 `list_connections protocol` 列是 AMQP 版本元组 `{0,9,1}`，**不是** TLS 状态；
>   要看 `ssl` / `ssl_protocol` / `ssl_cipher` 三列。

---

## 8. 遗留（明确未完成）

| 项 | 状态 | 影响 |
| :--- | :--- | :--- |
| Nacos 8848/9848 | 明文 | 控制面可被嗅探；需托管版或 mTLS 代理 |
| Seata（8091）/ PowerJob（7700） | 明文 | 旁路连接，未纳入本次改造 |
| 公网入口 | HTTP | 需要域名 + 证书 |
| 数据面双向认证 | 未开 | Redis/RabbitMQ 目前只加密、不校验客户端身份 |

> 数据面证书（redis / rabbitmq / elasticsearch）**已纳入** [`gen-internal-pki.ps1`](../docker/tls/gen-internal-pki.ps1)：
> 现在一次生成 **18 张**（15 个 Java 服务 + 3 个中间件），统一由内部 CA 签发、统一自检、统一到期检查。
> 其中 elasticsearch 显式使用 RSA-2048（ES 对 EC 私钥的支持不够稳妥），其余沿用 EC P-256。

---

## 9. 检查清单

- [ ] 默认档能启动（明文中间件 + MySQL TLS）；
- [ ] `TJ_DATA_PLANE_TLS=true` 时 `rabbit` 连接 `ssl=true`；
- [ ] 切换档位时没有残留 `ssl.bundle`（否则会强制 TLS）；
- [ ] ES 全加密档下 `ElasticsearchConfig` 日志显示 TLS=开启、认证=开启；
- [ ] 所有中间件证书 SAN 覆盖客户端使用的主机名/IP；
- [ ] 内部 CA 轮换时，Redis/RabbitMQ/ES 证书同步轮换；
- [ ] Nacos / Seata / PowerJob / 入口的明文链路已登记为已知风险。
