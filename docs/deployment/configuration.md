# Nacos 配置体系

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：基于 `docker/nacos/` 的配置发布、优先级、设备漂移检查与排查。

> 所有服务的配置都在 `docker/nacos/` 下的 YAML 里，通过 Nacos 下发。
> 各模块自己的 `src/main/resources/application.yaml` **只写"没连 Nacos 也能起"的默认值**。
>
> 发布方式与本地环境见 [`local-development.md`](local-development.md)。

---

## 1. 18 个配置文件

### 1.1 共享配置（`shared-*`，4 个）

| 文件 | 作用 |
| :--- | :--- |
| `shared-spring.yaml` | 所有服务共享：优雅停机、banner 关闭、**11 个 gRPC 客户端通道地址**、`tj.swagger.*` 文档开关、Knife4j 增强 UI |
| `shared-redis.yaml` | Redis 连接、lettuce 连接池（需要 `commons-pool2`）和 `tj.cache` 统一读缓存策略 |
| `shared-rabbitmq.yaml` | RabbitMQ 连接 + SCSt（`default-binder: rabbit`、延迟交换机、消费失败自动 DLQ）+ **`sms-out-0` 绑定** |
| `shared-logs.yaml` | 日志级别（`com.tjxt: debug`）、控制台/文件格式（含 `requestId`） |

**引用方式**（各服务的 `application.yaml` 里）：

```yaml
spring:
  config:
    import:
      - optional:nacos:shared-spring.yaml
      - optional:nacos:shared-rabbitmq.yaml
```

被 `shared-rabbitmq.yaml` 引入的应用共 **11 个**：tj-data、tj-user、tj-course、tj-pay、
tj-exam、tj-learning、tj-message、tj-trade、tj-search、tj-remark、tj-promotion。
**不引入它的是 tj-auth、tj-gateway、tj-media**（这三个不碰 MQ）。

### 1.2 各服务配置（15 个）

| 文件 | 主要内容 |
| :--- | :--- |
| `gateway-service.yaml` | 路由（`/auth/**`、`/user/**` … 带 `StripPrefix=1`）、CORS、`tj.auth.*` 鉴权配置、Knife4j 聚合 |
| `auth-service.yaml` | 数据源、RSA 密钥路径、issuer、token 有效期、白名单；**Knife4j UI 显式关闭**（只留 `/v3/api-docs` 供网关聚合） |
| `user-service.yaml` | 数据源、白名单 |
| `course-service.yaml` | 数据源、Seata Nacos 注册发现、PowerJob、MQ 绑定 |
| `data-service.yaml` | 数据源、PowerJob worker（**无 gRPC 端口**） |
| `exam-service.yaml` | 数据源、Seata Nacos 注册发现、`default_tx_group`、PowerJob |
| `learning-service.yaml` | 数据源、PowerJob、**8 个 SCSt 消费端** |
| `media-service.yaml` | 数据源、Swagger 扫描包 |
| `message-service.yaml` | 数据源、SMS stream function、PowerJob |
| `pay-service.yaml` | 数据源、MQ 绑定、PowerJob |
| `trade-service.yaml` | 数据源、订单/退款/延迟绑定、PowerJob |
| `search-service.yaml` | 数据源、`spring.elasticsearch.uris`、**5 个 SCSt 消费端（只消费不生产）** |
| `remark-service.yaml` | 数据源、点赞 MQ 绑定、PowerJob |
| `promotion-service.yaml` | 数据源、优惠券 MQ 消费端、PowerJob |
| `aigc-service.yaml` | AI 模型、知识库、会话和调用额度配置 |

---

## 2. 优先级

```
命令行 --xxx / -D   >   环境变量   >   Nacos 配置   >   模块内 application.yaml
```

所以：

- 本地 `application.yaml` 只是**兜底默认值**，线上以 Nacos 为准；
- 新增共享配置优先放 `shared-*.yaml`，不要抄进每个服务；
- 无论 `${TJ_*}` 写在哪个配置源里，最终都从**环境变量**取值（有就覆盖默认值）。

---

## 3. 什么该放 `shared-*`，什么不该

**该放共享配置的**：

- 所有服务都要的中间件连接（Redis、RabbitMQ）；
- 所有服务都开的开关（优雅停机、banner、Knife4j）；
- **由 client 库代发的绑定**（如 `message-api` 的 `AsyncSmsClient` 用 `sms-out-0`）——
  因为每个依赖该库的服务都要能找到这条绑定，写在某个服务的 yaml 里会导致其它服务**静默丢消息**
  （原理见 [`mq.md`](../data/mq.md) 规则 1 的推论）。

**不该放共享配置的**：

- 端口（`server.port` / `spring.grpc.server.port`）——每个服务不同；
- 数据源 —— 每个服务一个库；
- 服务的白名单 —— 每个服务只放行自己的免认证接口；
- 消费端绑定 —— `group` 必须每个消费者不同（见 [`mq.md`](../data/mq.md) 规则 4）。

---

## 4. 端口与地址都是 `${环境变量:默认值}`

**默认值对应"服务在宿主机跑、基础设施在 Docker"** 的现状：

```yaml
spring:
  grpc:
    client:
      channel:
        user-service:
          target: ${TJ_GRPC_USER_TARGET:static://127.0.0.1:11012}
```

所以那种情况下什么都不用配。一旦把业务服务放进容器（同一个 `tj-spring` 网络），
容器里的 `127.0.0.1` 指的是容器自己，就必须覆盖 —— 变量清单见
[`docker/nacos/shared-spring.yaml`](../../docker/nacos/shared-spring.yaml) 与各服务 `*-service.yaml`。

### 两类 gRPC 变量别混

| 变量 | 含义 |
| :--- | :--- |
| `TJ_GRPC_<自己>_PORT` | **我监听**哪个端口 |
| `TJ_GRPC_<下游>_TARGET` | **我连谁**（`static://` 前缀必须保留） |

---

## 5. 接口文档（Knife4j / springdoc）

开关在 `shared-spring.yaml`：

```yaml
tj:
  swagger:
    enable: true              # 开启文档装配
    enable-response-wrap: true # 返回值统一按 R<T> 展示
knife4j:
  enable: true
```

各服务只需在自己的 `*-service.yaml` 里覆盖 `tj.swagger.package-path`（Controller 所在包）。

| 服务 | 文档入口 |
| :--- | :--- |
| 普通业务服务 | `http://localhost:1001x/doc.html` |
| `auth-service` | **只暴露 `/v3/api-docs`**（供网关聚合），UI 关闭。需要界面就把 `knife4j.enable` 与 `springdoc.swagger-ui.enabled` 改成 `true` |
| 网关聚合 | `http://localhost:10010/doc.html`（集群配置生成每个服务的文档路由） |

> 网关是**响应式应用**，`Knife4jConfiguration` 带 `@ConditionalOnWebApplication(SERVLET)` 守卫，
> 不会在网关生效 —— 网关的文档由 `knife4j.gateway` 聚合。

---

## 6. 配置发布

`docker/nacos/` 下的 YAML 是**唯一事实来源**。它由
`node scripts/generate-nacos-configmap.mjs` 生成 Kubernetes ConfigMap
（`k8s/infra/nacos-config-source.yaml`），再由 Job `tj-nacos-config-init` 发布。
生成集群配置时会把 `lb://服务名` 改写成 `http://服务名:端口`，由 Kubernetes Service 将 HTTP 请求转给后端 Pod。

> 这一块以前内嵌在 `k8s/infra/platform-config.yaml` 里、和 `docker/nacos/` 各存一份，
> 只能靠人同步。现在 `platform-config.yaml` 只放 SQL / canal / seata 等与 Nacos 无关的 ConfigMap，
> CI 用 `node scripts/generate-nacos-configmap.mjs --check` 卡住漂移 ——
> 改了源文件却忘了重新生成，CI 直接失败，而不是在集群里出现"配置怎么都不生效"。

脚本行为（几个不显然的点）：

- 用 **Nacos 3.x 的管理 API** `POST /nacos/v3/admin/cs/config`（2.x 的 `/nacos/v1/cs/configs` 已不适用）；
- 请求体**手工做百分号编码 + 按 UTF-8 字节发送**，绕开 PowerShell 5.1 把中文按 ANSI 处理的问题；
- 发布后逐条**读回比对**内容，不一致就 `throw`（容器退出非 0）—— 不会静默发布半套配置；
- 排除 `application*` 文件，dataId = 文件名，group 默认 `DEFAULT_GROUP`。

```powershell
# 1) 改了 docker/nacos/ 之后：重新生成 ConfigMap 并更新到集群
node scripts/generate-nacos-configmap.mjs
kubectl -n tj apply -f k8s/infra/nacos-config-source.yaml

# 2) 重跑 Nacos 发布 Job
kubectl delete job -n tj tj-nacos-config-init --ignore-not-found=true
kubectl apply -f k8s/init/nacos-config-job.yaml -n tj
kubectl wait job -n tj tj-nacos-config-init --for=condition=complete --timeout=10m
```

> 如果这次同时改了 `db/schema.sql` 或 canal / seata 的配置，再跑一次
> `./k8s/generate-platform-config.ps1` 并 apply `k8s/infra/platform-config.yaml`。
> 两个脚本互不覆盖：`platform-config.yaml` 已经不再包含 Nacos 配置。

---

## 7. 本地默认值 vs Nacos：漂移检查

`docker/nacos/` 是运行时配置的唯一来源；各服务 `application.yaml` 的 `tj.*` 只是兜底。
两边各改各的，就会出现「本地改了、线上还是旧值」。`scripts/check-config-drift.mjs`
把每个服务的 `tj.*` 与 `docker/nacos/<spring.application.name>.yaml` 按点号键对比：

- **仅本地**：只在 `application.yaml`（含 `application-local.yaml` 覆盖）里有；
- **仅 Nacos**：只在 Nacos 里有——生产独有配置（如 `tj.pay.*`、`tj.ali.*`、
  `tj.auth.headers`、各服务的文档扫描包），**不算失败**；
- **值不同**：两边都有但值不同。

```powershell
node scripts/check-config-drift.mjs            # 报告模式，CI 当前用这个
node scripts/check-config-drift.mjs --strict   # 有未白名单的「仅本地/值不同」则退出 1
node scripts/check-config-drift.mjs --whitelist scripts/config-drift-whitelist.json
```

白名单 `scripts/config-drift-whitelist.json` 用来声明本地 dev 专属键（例如
`application-local.yaml` 里的 classpath 测试密钥），每条必须写 `reason`。
`application-local.yaml` 的值会覆盖同名键后参与比较，所以其中的 dev 键要在白名单登记。
`server.port`、`spring.datasource.*` 这类每个环境本就不同的配置不在比较范围内。

### 已知漂移（当前不阻断）

| 服务 | 键 | 说明 |
| :--- | :--- | :--- |
| `aigc-service` | `tj.ai.*`（20 个） | **2026-12-13 决定保持本地**：AI 模型/端点/额度只在模块 `application.yaml` 兜底，不进 Nacos；已加入 `scripts/config-drift-whitelist.json`，`--strict` 不再报。新增 AI 配置继续留在模块内。 |
| `auth-service` | `tj.auth.jwt.private-key-path` / `public-key-path` / `allow-default-key` | `application-local.yaml` 的 local profile 覆盖，已在白名单声明；部署仍按 Nacos 的 `file:/app/keys` 或环境变量。 |

CI 在「Check Nacos config is generated from source」之后运行报告模式；
漂移清零后把 `ci.yaml` 里那一步改成 `--strict` 即可开始卡住。

---

## 8. 排查手册

| 现象 | 排查方向 |
| :--- | :--- |
| 改了 Nacos 配置但不生效 | ① 配置有没有真正发布（Nacos 控制台看 dataId 的内容）；② 服务是否 import 了该文件；③ 本地 `application.yaml` 是否有同名键把它盖住（本地优先级**低于** Nacos，但要确认没写成命令行参数） |
| 服务起不来，报 `Failed to determine a suitable driver class` | 该服务的 `*-service.yaml` 里没有 `spring.datasource.url` |
| 服务起不来，报 IOException 连不上配置中心 | `NACOS_SERVER` 变量/默认值不对，或 Nacos 未就绪 |
| 某服务收不到 MQ 消息，别的服务正常 | 它的绑定是不是只写在**自己**的 yaml 里，而实际发送方是别的服务（见 §3） |
| 日志里没有 `requestId` | `shared-logs.yaml` 没被 import |
| 网关 40100「认证服务暂不可用」 | 网关需要通过服务发现拿 auth 的 `/jwks` 公钥，先确认 auth 起来了 |
