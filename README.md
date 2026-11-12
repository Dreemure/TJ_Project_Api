# 天机学堂后端（TJ_Project_Api）

黑马天机学堂的后端微服务实现，基于 **Spring Boot 4.1.1 + Spring Cloud 2025.1.3 + Spring Cloud Alibaba 2025.1.0.0 + Java 25**。

- **统一包名**：`com.tjxt.*`（Maven groupId 同为 `com.tjxt`）
- **模块规模**：根 pom 下 **17 个顶层模块**，其中 `tj-message` / `tj-pay` 是聚合模块
  （各含 `*-api` / `*-domain` / `*-service` 三个子模块），合计 **23 个 Maven 模块 / 15 个可部署服务**
- **服务间调用**：gRPC（`spring-boot-starter-grpc-client/server` + protobuf 代码生成）
- **认证鉴权**：Spring Security 7 + JWT（RS256，java-jwt）
- **网关**：Spring Cloud Gateway（WebFlux）+ 响应式 Security
- **数据库**：MySQL 8（MyBatis-Plus）、Redis（缓存/分布式锁/权限表）、Elasticsearch（Canal 同步）
- **消息**：Spring Cloud Stream + RabbitMQ（替代老项目 spring-amqp）
- **分布式事务**：Seata 2.5.0（`org.apache.seata`）
- **定时任务**：PowerJob（替代老项目 xxl-job）
- **文档**：Knife4j（服务端）+ knife4j-gateway（网关聚合）
- **可观测**：SkyWalking + Graylog + Logback/SLF4J、Actuator、Sentinel

- **前端**：`TJ_Project_Protal`（Vue 3 学生端）、`TJ_Project_Admin`（Vue 3 管理后台）、
  `TJ_Project_Mp`（uni-app 微信小程序）
- **小程序 BFF**：`TJ_Project_Mp_Api`（Elysia），保留小程序身份与展示模型，
  业务通过 Java 网关访问，OpenAPI 文件可直接导入 Apifox

---

## 快速开始（本地 IDE 运行）

```bash
# 1) 起基础设施（MySQL / Redis / RabbitMQ / ES / Nacos / Seata / PowerJob …）
#    注意：只起基础设施，不要 `docker compose up -d` 起全部 ——
#    compose 里也定义了 15 个业务服务，但它们的镜像要先有 jar 才能构建成功。
pwsh -File docker/scripts/start-local.ps1

# 2) 等一次性任务跑完并发布 Nacos 配置（tj-nacos-init 与 tj-es-init 都是跑完即退出）
docker compose logs -f tj-nacos-init
docker compose logs -f tj-es-init

# 3) 构建（测试代码会编译，但不执行 —— 各服务的 *ApplicationTests 需要真实中间件）
mvn clean install -DskipTests

# 4) 按顺序启动：auth(10011) → gateway(10010) → 其它业务服务
```

启动完整业务服务前，先生成本地随机数据库密码、字段密钥和内部 PKI：

```powershell
pwsh -File docker/scripts/generate-local-security.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File k8s/generate-security-secrets.ps1
cd docker
docker compose -f docker-compose.yaml -f docker-compose.secure.yaml up -d
```

安全拓扑说明见 [`docs/security-hardening.md`](docs/security-hardening.md)。

> `docker compose up -d`（不带服务名）会连 15 个业务服务一起构建，
> 而它们在 `Dockerfile.service` 里是 `COPY ${JAR_FILE} app.jar` —— **没先构建 jar 就会失败**。
> 两种跑法的取舍见 [`docs/local-development.md`](docs/local-development.md) §2。

验证：

```bash
# 公开接口（白名单）：应返回标准 JWK Set
curl http://localhost:10010/auth/jwks

# 登录拿 token
curl -X POST http://localhost:10010/auth/v2/accounts/login \
     -H 'Content-Type: application/json' \
     -d '{"cellPhone":"13800000000","password":"123456"}'

# 带 token 访问受保护接口 → 200；不带 → 401
curl -i http://localhost:10010/user/users/1 -H "authorization: <access token>"
```

> ⚠️ **必须走网关**（10010）。直连服务端口没有网关注入的 `user-info` 头，等价于未登录。
>
> ⚠️ **网关需要通过服务发现拿到 auth 的 `/jwks` 公钥**，所以 auth 必须先起来；
> auth 不在时网关验签会返回 40100（认证服务暂不可用）。

完整环境说明（Nacos 配置发布、端口、变量覆盖、把业务服务也放进 Docker）见
[`docs/local-development.md`](docs/local-development.md)。

---

## 快速开始（Kubernetes 全量运行）

项目提供完整的 K8s 资源，包含 15 个 Java 服务、Portal、Admin、MP BFF、MySQL、Redis、
Nacos、RabbitMQ、Seata、PowerJob、Elasticsearch、Canal、Sentinel、SkyWalking
和 Graylog。部署后不再需要 Docker Compose 运行整套环境。

```powershell
# 1) 启用 Docker Desktop Kubernetes，并准备 ingress-nginx
# 2) 构建 Java、前端和 Elasticsearch 镜像
.\k8s\build-images.ps1

# 3) 按基础设施 -> 初始化任务 -> 应用三阶段部署
.\k8s\deploy.ps1 -SkipBuild
```

完整步骤、首次数据迁移、前端构建参数和验收清单见
[`docs/kubernetes-deployment.md`](docs/kubernetes-deployment.md)。
如果已有 Nacos 和网关，请先阅读 [`docs/kubernetes-next-steps.md`](docs/kubernetes-next-steps.md)，当前完整清单会创建自己的配置中心和网关。

---

## 服务与端口

**gRPC 端口约定 = HTTP 端口 + 1000**（避免同机多服务抢默认 9090）。
服务名与 Nacos 配置文件名、gRPC 通道名三者一致（如 `user-service`）。

| 服务名              | HTTP       | gRPC       | 数据库         |
| :------------------ | :--------- | :--------- | :------------- |
| `gateway-service`   | **10010**  | —          | —              |
| `auth-service`      | **10011**  | 11011      | `tj_auth`      |
| `user-service`      | **10012**  | 11012      | `tj_user`      |
| `course-service`    | **10013**  | 11013      | `tj_course`    |
| `data-service`      | **10014**  | —          | `tj_data`      |
| `exam-service`      | **10015**  | 11015      | `tj_exam`      |
| `learning-service`  | **10016**  | 11016      | `tj_learning`  |
| `media-service`     | **10017**  | 11017      | `tj_media`     |
| `message-service`   | **10018**  | 11018      | `tj_message`   |
| `pay-service`       | **10019**  | 11019      | `tj_pay`       |
| `trade-service`     | **10020**  | 11020      | `tj_trade`     |
| `search-service`    | **10021**  | 11021      | `tj_search`    |
| `remark-service`    | **10022**  | 11022      | `tj_remark`    |
| `promotion-service` | **10023**  | 11023      | `tj_promotion` |
| `aigc-service`      | **10024**  | 11024      | Redis 会话与知识库 |

端口由 Nacos 的 `*-service.yaml` 下发（`server.port` 与 `spring.grpc.server.port`），
也可用环境变量覆盖（`TJ_GRPC_<服务名>_PORT` 等）。

---

## 模块一览

| 模块                  | 说明                                                                                                                                          |
| :-------------------- | :-------------------------------------------------------------------------------------------------------------------------------------------- |
| `tj-common`           | 通用工程：统一响应 `R<T>`、全局异常、Fastjson2、MyBatis-Plus 插件与审计字段填充、Redisson/`@Lock`、MQ 助手、Knife4j、虚拟线程、认证协议常量   |
| `tj-microservice-sdk` | 共享契约：9 个 `.proto` + 9 个 `*GrpcClient`、`UserContext`/`UserContextFilter`、gRPC 双端用户透传、`RoleCache`/`CategoryCache`、各服务 DTO     |
| `tj-gateway`          | 网关：JWT 验签（JWKS）、白名单、路径级鉴权、`user-info` 透传、401/403 统一 JSON、文档聚合。所有外部请求的统一门卫                             |
| `tj-auth`             | 认证服务：登录/刷新/登出（RS256 签发）、`/jwks` 公钥、角色-权限-菜单维护、权限表写 Redis                                                      |
| `tj-user`             | 用户服务（账号、用户信息）                                                                                                                    |
| `tj-course`           | 课程服务（分类、课程、目录、章节）                                                                                                            |
| `tj-learning`         | 学习服务（课表、学习记录、积分、签到）                                                                                                        |
| `tj-exam`             | 考试服务（题目、考试记录）                                                                                                                    |
| `tj-search`           | 搜索服务（ES 检索，**只消费 MQ 不生产**）                                                                                                     |
| `tj-trade`            | 交易服务（下单、订单、退款）                                                                                                                  |
| `tj-pay`              | 支付服务（IJPay：支付宝/微信）                                                                                                                |
| `tj-promotion`        | 促销服务（优惠券）                                                                                                                            |
| `tj-media`            | 媒资服务（OSS V2 存文件、VOD V2 管视频）                                                                                                      |
| `tj-message`          | 消息中心（短信、站内信）                                                                                                                      |
| `tj-remark`           | 评价/点赞服务                                                                                                                                 |
| `tj-data`             | 数据服务（统计）                                                                                                                              |

---

## 构建与测试

```bash
# 全量构建（跳过测试执行，但会编译测试代码）
mvn clean install -DskipTests

# 只构建某模块及其依赖
mvn -pl tj-gateway -am install -DskipTests

# 纯单元测试（不依赖 Nacos / MySQL / Redis）
mvn -pl tj-common,tj-microservice-sdk,tj-gateway,tj-auth test

# 集成测试（需要真实中间件，默认被根 pom 的 excludedGroups 排除）
mvn -pl tj-search -am test -DexcludedGroups= -Dgroups=integration
```

---

## 学习助手

`tj-aigc` 提供对话、课程推荐、预下单和知识库。前端入口与配置见 [接入说明](docs/aigc-integration.md)。

## 文档索引

完整索引见 [`docs/README.md`](docs/README.md)。

| 文档 | 讲什么 |
| :--- | :--- |
| [`docs/architecture.md`](docs/architecture.md) | 整体架构：模块依赖关系、一次请求的完整链路、包结构与自动装配约定 |
| [`docs/configuration.md`](docs/configuration.md) | **Nacos 配置体系**：18 个配置文件的分工、优先级、`shared-*` 该放什么 |
| [`docs/cache.md`](docs/cache.md) | **Redis 缓存策略**：TTL 抖动、空值墓碑、并发重建、业务缓存与监控指标 |
| [`docs/security-hardening.md`](docs/security-hardening.md) | **安全加固**：独立数据库账号、mTLS、CRL、安全头、CSP 与字段加密 |
| [`docs/local-development.md`](docs/local-development.md) | **Docker 本地依赖环境**：36 个服务、启动顺序、环境变量清单、重置数据库 |
| [`docs/kubernetes-deployment.md`](docs/kubernetes-deployment.md) | **Kubernetes 全量部署**：后端、Portal/Admin、全部中间件、镜像构建、三阶段部署与数据迁移 |
| [`docs/kubernetes-summary.md`](docs/kubernetes-summary.md) | **Docker 与 Kubernetes 教学**：Dockerfile、镜像、容器、Pod 的关系，以及外部 Nacos/网关模式 |
| [`docs/public-repository.md`](docs/public-repository.md) | **公开仓库前检查**：代码来源、许可证、密钥清理、历史检查和 GitHub 可见性修改步骤 |
| [`docs/authentication.md`](docs/authentication.md) | **认证与鉴权**：职责分工、端到端流程、Token 设计、白名单与路由前缀、权限表、排查手册 |
| [`docs/mq.md`](docs/mq.md) | **消息队列（RabbitMQ）**：接线模型、八条硬规则、全量绑定现状矩阵、排查手册、新增事件 checklist |
| [`docs/search.md`](docs/search.md) | 搜索服务：ES 索引与查询、Canal 与 MQ 的分工、**首页热门搜索接口**、索引 mapping |
| [`docs/grpc.md`](docs/grpc.md) | gRPC：Stub 选型与 checked 异常、双 `UserContext`、通道配置、当前实现进度 |
| [`docs/database.md`](docs/database.md) | 数据库：14 个业务库的分工、表结构来源、Canal→ES 同步、ER 图 |
| [`docs/media.md`](docs/media.md) | 媒资模块：OSS V2 + VOD V2 分工、**播放地址契约（前端必读）**、上传流程、配置 |
| [`docs/internal-tls.md`](docs/internal-tls.md) | 内部传输安全：现状风险清单、端口收敛、内部 TLS、mTLS 落地步骤 |
| [`docs/security-rollout.md`](docs/security-rollout.md) | **内部加密落地方案**：分阶段步骤与验收标准、端口收敛、未决项；请求签名的取舍演变（当时不做 → 后来做上） |
| [`docs/jvm-tuning.md`](docs/jvm-tuning.md) | **JVM 调优**：JDK 25 AOT cache、每服务内存预算、`MaxRAMPercentage` 与 cgroup 感知 |
| [`docs/graalvm.md`](docs/graalvm.md) | **GraalVM**：JDK 25 AOT cache 与 native image 的区别、本项目的硬阻塞 |
| [`docker/tls/README.md`](docker/tls/README.md) | 内部 PKI（mTLS 证书）：生成 / 属性说明 / 轮换 / 生产注意事项 |
| [`docs/rollout.md`](docs/rollout.md) | 发布顺序：契约演进与滚动发布、回滚、检查清单 |

---

## 许可

本项目仅用于学习与技术研究，复刻自黑马程序员「天机学堂」课程项目。
