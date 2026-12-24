# 本地 YAML、Nacos 与 Spring Boot 自动配置

> **状态**：现行
> **最后核对**：2026-12-24
> **适用**：决定配置放在哪里，跟踪共享配置从发布到生效的过程，排查服务启动时缺少配置的问题。

## 新增配置时怎么选

先看要复用的内容。多个服务共用一个 **参数值**，可以把它放进 Nacos 的共享文件。多个服务共用一段 **创建组件的 Java 代码**，可以在公共模块里写 Spring Boot 自动配置。两种做法常常一起使用。

| 需要解决的问题 | 放在哪里 | 项目示例 |
| :--- | :--- | :--- |
| 服务启动时叫什么、去哪找 Nacos、需要加载哪些文件？ | 各服务的 `src/main/resources/application.yaml` | `spring.application.name`、`spring.cloud.nacos.server-addr`、`spring.config.import` |
| 哪些默认值跟着这个模块的代码一起发布？ | 模块的 `application.yaml`，本机开发专用值可放 `application-local.yaml` 并启用 `local` 环境 | Flyway 脚本路径、学习助手的 `tj.ai.*` 模型和额度默认值 |
| 哪些参数要让多个服务一起调整？ | Nacos 的 `shared-*.yaml`，由用到它的服务显式导入 | Redis 地址、RabbitMQ 连接参数、日志格式 |
| 哪些部署参数只影响一个服务？ | Nacos 的 `<服务名>.yaml` | `course-service.yaml` 连接 `tj_course`，`aigc-service.yaml` 连接 `tj_aigc`。各自的端口、消费组、白名单也按服务维护 |
| 多个服务如何按同一套规则创建 Bean？ | 公共模块的自动配置类和 `AutoConfiguration.imports` | `tj-common` 的 `RedissonConfig` 创建客户端，`MqConfig` 注册消息拦截器和转换器 |
| 密码和模型密钥随部署环境变化，实际值从哪里来？ | 部署环境变量或 Kubernetes Secret，YAML 引用占位符 | `${TJ_MYSQL_PASSWORD:}`、`${TJ_AI_API_KEY:}` |

例如，学习助手从连接池获取连接的最长等待时间由 [aigc-service.yaml](../../docker/nacos/aigc-service.yaml) 的 `spring.datasource.hikari.connection-timeout` 控制。默认模型由[模块配置](../../tj-aigc/src/main/resources/application.yaml)里的 `tj.ai.model` 指定，部署时也可以设置 `TJ_AI_MODEL`。两者都只影响学习助手，区别在于谁维护它、什么时候发布。

---

## 1. Nacos 配置文件

[docker/nacos](../../docker/nacos) 下有 4 份共享 YAML、15 份服务 YAML。网关还用两份 JSON 配置 Sentinel 规则。

### 1.1 共享配置（`shared-*`，4 个）

| 文件 | 作用 |
| :--- | :--- |
| `shared-spring.yaml` | 优雅停机、启动横幅开关、gRPC 客户端通道地址和超时、`tj.swagger.*` 文档开关、Knife4j 增强 UI |
| `shared-redis.yaml` | Redis 连接、lettuce 连接池（需要 `commons-pool2`）和 `tj.cache` 统一读缓存策略 |
| `shared-rabbitmq.yaml` | RabbitMQ 连接 + SCSt（`default-binder: rabbit`、延迟交换机、消费失败自动 DLQ）+ **`sms-out-0` 绑定** |
| `shared-logs.yaml` | 日志级别、控制台格式（含 `requestId` 和 `traceId`）、日志文件名和保留设置 |

例如课程服务导入了 `shared-rabbitmq.yaml`，学习助手只导入了 `shared-spring.yaml`、`shared-redis.yaml` 和 `shared-logs.yaml` 这三份共享配置。第 3 节以课程服务为例说明导入过程。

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
| [`aigc-service.yaml`](../../docker/nacos/aigc-service.yaml) | HTTP 端口、`tj_aigc` 数据源、HikariCP 连接超时和 Swagger 扫描包 |

---

## 2. 优先级

```
命令行 --xxx  >  JVM 系统属性 -Dxxx  >  环境变量  >  本地 YAML 导入的 Nacos 配置  >  声明导入的本地 YAML
```

上面按优先级从高到低列出本项目常用的来源。多个来源定义同一个属性时，优先级高的值生效。同一份 `spring.config.import` 列表中，后导入的文件可以覆盖先导入的同名属性。项目将各自的服务配置放在共享配置后面。 [Spring Boot 外部配置](https://docs.spring.io/spring-boot/reference/features/external-config.html)

占位符可以给一个属性提供默认值。例如 `shared-redis.yaml` 的 `spring.data.redis.host` 写成 `${TJ_REDIS_HOST:127.0.0.1}`。应用启动时解析 `TJ_REDIS_HOST`，没有提供时使用 `127.0.0.1`。

---

## 3. 全局配置如何登记和生效

以课程服务的 Redis 客户端为例。**发布到 Nacos** 让服务能按名称读到参数，**在服务中导入** 决定它会读哪些参数，**登记自动配置类** 让 Spring Boot 找到使用这些参数的 Java 代码。

```mermaid
flowchart TD
    Source["docker/nacos/shared-redis.yaml"] -->|发布脚本| Nacos["Nacos 保存一份配置"]
    Local["课程服务 application.yaml"] -->|spring.config.import 指定文件| Load["课程服务读取配置"]
    Nacos --> Load
    Load --> Env["当前服务的 Spring Environment"]
    Jar["tj-common.jar 中的 AutoConfiguration.imports"] --> Config["Spring Boot 找到 RedissonConfig"]
    Env -->|检查 host 并绑定连接参数| Config
    Config -->|条件满足且没有同类型 Bean| Client["在课程服务中创建 RedissonClient"]
```

### 3.1 发布到 Nacos

1. 在 [shared-redis.yaml](../../docker/nacos/shared-redis.yaml) 中写入 `spring.data.redis.host`、端口等属性。新增一个共享文件时，沿用 `shared-*.yaml` 命名，放到同一目录。
2. [发布脚本](../../docker/nacos/import-nacos.ps1) 遍历目录，以文件名作为 Data ID。项目默认使用 `public` 命名空间和 `DEFAULT_GROUP` 分组。服务通过这三个值找到同一份配置。Kubernetes 环境先生成 ConfigMap，再由 Job 执行发布脚本，命令见第 6 节。
3. 在 Nacos 控制台按命名空间、分组和 Data ID 查找，确认内容已更新。仅修改仓库或生成 ConfigMap 时，线上 Nacos 仍使用上次发布的内容。

### 3.2 在需要的服务中导入

[课程服务的 application.yaml](../../tj-course/src/main/resources/application.yaml) 指定了服务名、Nacos 连接信息和导入清单。下面节选与导入相关的部分。

```yaml
spring:
  application:
    name: course-service
  config:
    import:
      - optional:nacos:shared-spring.yaml
      - optional:nacos:shared-redis.yaml
      - optional:nacos:shared-rabbitmq.yaml
      - optional:nacos:shared-logs.yaml
      - optional:nacos:${spring.application.name}.yaml
```

启动时，`spring-cloud-starter-alibaba-nacos-config` 提供的加载器按清单读取配置，最后一项会展开为 `course-service.yaml`。Spring 将读取的属性放进当前服务的 `Environment`，供 `@Value`、`@ConfigurationProperties` 和自动配置使用。`shared-` 是仓库的命名约定，新增共享文件后要把它加入每个使用方的 `spring.config.import`。给已导入的文件新增属性时，可直接沿用原来的导入项。 [Spring Cloud Alibaba 配置导入](https://sca.aliyun.com/docs/2025.x/user-guide/nacos/advanced-guide/)

`optional:` 允许缺少该配置时继续加载其他配置。后续创建组件仍需要必要的参数。例如 `TJ_MYSQL_HOST` 只是 JDBC 地址中的一个占位符。学习助手缺少 `aigc-service.yaml` 时，单独设置这个变量无法生成完整的 `spring.datasource.url`。如果其他来源也没提供 JDBC URL，业务数据源就无法正常初始化。

### 3.3 登记共用的 Java 配置类

课程服务通过 `tj-microservice-sdk` 引入 `tj-common`。Spring Boot 读取依赖包里的 [AutoConfiguration.imports](../../tj-common/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports)，找到 [RedissonConfig](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Redisson/RedissonConfig.java)。它检查所需类和 `spring.data.redis.host`，绑定 Redis 参数，并在缺少 `RedissonClient` 时创建一个。每个服务都在自己的 Spring 容器里创建和使用 Bean。

同样的分工也适用于 MQ。[shared-rabbitmq.yaml](../../docker/nacos/shared-rabbitmq.yaml) 提供连接信息和 `sms-out-0` 绑定，使用 `AsyncSmsClient` 发短信的服务都需要能读取这条绑定。[MqConfig](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Mq/MqConfig.java) 负责注册转换器和通道拦截器，各服务在自己的 Nacos 配置中声明消费绑定和消费组。具体登记步骤见[全局自动配置如何登记](../guides/spring-annotations.md#全局自动配置如何登记)。

| 本次改动 | 需要登记的内容 |
| :--- | :--- |
| 调整已有的 Redis 地址 | 更新 `shared-redis.yaml` 或部署环境中的 `TJ_REDIS_HOST`，已有的导入项和配置类可以继续使用 |
| 新增一份共享 YAML | 发布新文件，在每个使用方的 `spring.config.import` 添加对应 Data ID，并在代码里读取所需属性 |
| 给已登记的配置类增加一个 Bean | 在配置类中增加 `@Bean` 方法，按需指定生效条件。清单中已有该配置类的一行记录 |
| 新增一个供多个服务复用的自动配置类 | 在公共模块编写配置类，在该模块的 `AutoConfiguration.imports` 追加完整类名，确保使用方依赖包含它的 JAR |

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

修改 Nacos 配置时编辑 `docker/nacos/` 下的源文件。[生成脚本](../../scripts/generate-nacos-configmap.mjs) 将配置和导入脚本写入 [Kubernetes ConfigMap](../../k8s/infra/nacos-config-source.yaml)。生成时会把网关路由的 `lb://服务名` 改成 `http://服务名:端口`，由 Kubernetes Service 转发请求。CI 用 `node scripts/generate-nacos-configmap.mjs --check` 核对生成结果，有差异时构建失败。

本机 Nacos 使用 `./docker/nacos/import-nacos.ps1` 发布。集群中由 [tj-nacos-config-init](../../k8s/init/nacos-config-job.yaml) 挂载 ConfigMap 并执行同一脚本。脚本跳过 `application*` 文件，用 UTF-8 编码向 Nacos 3.x 的 `POST /nacos/v3/admin/cs/config` 提交配置，再逐条读回比对。任何一项发布或比对失败时脚本都会报错。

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

## 7. 检查本地和 Nacos 的配置差异

[检查脚本](../../scripts/check-config-drift.mjs) 比较仓库中每个服务本地 YAML 和 `docker/nacos/<spring.application.name>.yaml` 的 `tj.*` 属性。要确认运行环境中的值，还需要检查实际发布的 Data ID 和服务的环境变量。

- **仅本地**：只在 `application.yaml`（含 `application-local.yaml` 覆盖）里有；
- **仅 Nacos**：只在 Nacos 里有——生产独有配置（如 `tj.pay.*`、`tj.ali.*`、
  `tj.auth.headers`、各服务的文档扫描包），**不算失败**；
- **值不同**：两边都有但值不同。

```powershell
node scripts/check-config-drift.mjs            # 报告模式，CI 当前用这个
node scripts/check-config-drift.mjs --strict   # 有未白名单的「仅本地/值不同」则退出 1
node scripts/check-config-drift.mjs --whitelist scripts/config-drift-whitelist.json
```

有意保留在本地的 `tj.*` 属性登记在[配置差异白名单](../../scripts/config-drift-whitelist.json)，每条写明 `reason`。脚本用 `application-local.yaml` 覆盖同名属性后参与比较。白名单只影响检查结果。`server.port` 和 `spring.datasource.*` 在检查范围之外。

### 已登记的例外

| 服务 | 键 | 说明 |
| :--- | :--- | :--- |
| `aigc-service` | `tj.ai.*` | 学习助手在模块中维护模型、接口地址和额度默认值，部署时通过 `TJ_AI_*` 变量覆盖。数据源由 Nacos 的 `aigc-service.yaml` 提供。 |
| `auth-service` | `tj.auth.jwt.private-key-path` / `public-key-path` / `allow-default-key` | `application-local.yaml` 的 local profile 覆盖，已在白名单声明；部署仍按 Nacos 的 `file:/app/keys` 或环境变量。 |

CI 在检查 ConfigMap 之后运行报告模式，详细步骤见 [ci.yaml](../../.github/workflows/ci.yaml)。

---

## 8. 排查手册

| 现象 | 排查方向 |
| :--- | :--- |
| 改了 Nacos 配置但不生效 | 核对实际发布的命名空间、分组和 Data ID，检查服务导入清单及优先级更高的同名属性。对于启动时创建的连接池，更新配置后重新启动服务验证 |
| 服务起不来，报 `Failed to determine a suitable driver class` | 检查服务是否加载了对应的 `spring.datasource.url`，再核对 JDBC 地址和运行时驱动依赖 |
| 服务起不来，报 IOException 连不上配置中心 | `NACOS_SERVER` 变量/默认值不对，或 Nacos 未就绪 |
| 某服务收不到 MQ 消息，别的服务正常 | 它的绑定是不是只写在**自己**的 yaml 里，而实际发送方是别的服务（见 §3） |
| 日志里没有 `requestId` | `shared-logs.yaml` 没被 import |
| 网关 40100「认证服务暂不可用」 | 网关需要通过服务发现拿 auth 的 `/jwks` 公钥，先确认 auth 起来了 |
