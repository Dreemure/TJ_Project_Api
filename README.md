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

## 快速开始（Kubernetes）

按模块查 YAML、读字段和跟踪请求路径，见 [K8s 学习指南](k8s/README.md)和 [YAML 字段字典](k8s/yaml-field-reference.md)。

在同一目录检出后端、`TJ_Project_Admin`、`TJ_Project_Protal` 和
`TJ_Project_Mp_Api`。准备 JDK 25、Maven、PowerShell 7.2+、OpenSSL、Docker Compose v2、kubectl
和一个带默认 StorageClass 的本地 Kubernetes 集群。在本仓库依次运行。

```powershell
kubectl config current-context
./k8s/build-images.ps1
./k8s/generate-security-secrets.ps1
./k8s/deploy.ps1 -DemoAccounts
```

Compose 用于构建镜像。部署脚本按基础设施、初始化 Job、应用的顺序发布 Kubernetes 资源。
默认面向单节点学习集群，运行 14 个 Java 服务（含网关）、Portal、Admin、小程序 BFF
及中间件。支付默认关闭，观测组件和 Ingress 可以按需开启。

部署完成后，按手册的「从本机访问」开启端口转发。手册也包含手动部署命令和集群内 Service 地址。[Kubernetes 部署手册](docs/deployment/kubernetes.md)
使用 IDE 或运行本地测试见 [开发说明](docs/deployment/local-development.md)。

联调 Java 网关接口可导入 [OpenAPI 3.1 JSON](openapi/tj-api.openapi.json)。[接口文档与导出方式](docs/operations/openapi.md)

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

## 目录结构

```text
.
├── tj-common/              # 通用工具、异常、上下文
├── tj-microservice-sdk/    # 微服务公共 SDK
├── tj-gateway/             # 网关（端口 10010）
├── tj-auth/                # 认证、JWT 签发与校验
├── tj-user/  tj-course/  tj-data/  tj-exam/  tj-learning/
├── tj-media/ tj-message/ tj-pay/   tj-trade/ tj-search/
├── tj-remark/ tj-promotion/ tj-aigc/        # 业务服务
├── docker/                 # 镜像构建、本地 Nacos/MySQL/Redis 等配置
├── db/                     # 初始化 SQL 与迁移
├── k8s/                    # Kubernetes 清单与部署脚本
├── openapi/                # 导出的 OpenAPI 文档
├── docs/                   # 架构、数据、部署、安全、运维文档
└── scripts/                # 配置生成、漂移检查、密钥轮换
```

## 本地启动（IDE，可选）

仓库默认的本地启动方式是上面的 Kubernetes 一键部署。若要在 IDE 里单服务调试：

1. 先按 [`docs/deployment/local-development.md`](docs/deployment/local-development.md) 启动 K8s 开发环境（MySQL、Redis、RabbitMQ、Nacos 等）。
2. 按下表设置环境变量（`local` profile 已带一套本地默认值）。
3. 启动网关：`mvn -pl tj-gateway -am spring-boot:run`；业务服务把 `tj-gateway` 换成对应模块即可。

## 环境变量

只列变量名、默认值与用途，不包含任何真实密钥。

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `NACOS_SERVER` | `127.0.0.1:8848` | Nacos 地址 |
| `NACOS_USERNAME` / `NACOS_PASSWORD` | `nacos` / `nacos` | 学习环境默认值，生产必须替换 |
| `TJ_MYSQL_HOST` / `TJ_MYSQL_PORT` | `127.0.0.1` / `3306` | 本地数据库 |
| `TJ_MYSQL_USERNAME` / `TJ_MYSQL_PASSWORD` | 各服务不同（如 `tj_user`）/ 空 | 按库授权，不要把生产口令写进仓库 |
| `TJ_MYSQL_ROOT_PASSWORD` | 无默认，必填 | 仅建库/迁移使用 |
| `TJ_REDIS_HOST` / `TJ_REDIS_PORT` | `127.0.0.1` / `6379` | Redis |
| `TJ_RABBITMQ_HOST` / `TJ_RABBITMQ_PORT` | `127.0.0.1` / `5672` | RabbitMQ |
| `TJ_RABBITMQ_USERNAME` / `TJ_RABBITMQ_PASSWORD` | `admin` / `admin123` | 学习环境默认值 |
| `TJ_JWT_PRIVATE_KEY` / `TJ_JWT_PUBLIC_KEY` | 空；容器内默认 `file:/app/keys/*.pem` | 生产必须注入自己的密钥对，禁止使用仓库内开发密钥 |
| `TJ_JWT_ALLOW_DEFAULT_KEY` | `false` | 仅本地 `local` profile 可设 `true` |
| `TJ_ELASTICSEARCH_URIS` | `http://127.0.0.1:9200` | 搜索服务 |
| `TJ_AI_API_KEY` | 空 | 不配置时 AIGC 相关功能不可用 |
| `TJ_WX_APPID` / `TJ_WX_SECRET` | 空 | 不配置时微信登录不可用 |
| `ALIYUN_SMS_ACCESS_KEY_ID` / `ALIYUN_SMS_ACCESS_KEY_SECRET` | 空 | 不配置时短信不可用 |
| `ALIPAY_APP_ID` / `ALIPAY_MERCHANT_PRIVATE_KEY` | 空 | 不配置时支付不可用 |

CI：GitHub Actions [`ci.yaml`](.github/workflows/ci.yaml) 在 push/PR 时执行构建与测试；本地直接用上面的 Maven 命令即可。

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

`tj-aigc` 提供对话、课程推荐、预下单和知识库。前端入口与配置见 [接入说明](docs/services/aigc-integration.md)。

## 文档索引

完整索引见 [`docs/README.md`](docs/README.md)。

| 文档 | 讲什么 |
| :--- | :--- |
| [`docs/architecture/overview.md`](docs/architecture/overview.md) | 整体架构：模块依赖关系、一次请求的完整链路、包结构与自动装配约定 |
| [`docs/deployment/configuration.md`](docs/deployment/configuration.md) | **Nacos 配置体系**：18 个配置文件的分工、优先级、`shared-*` 该放什么 |
| [`docs/data/cache.md`](docs/data/cache.md) | **Redis 缓存策略**：TTL 抖动、空值墓碑、并发重建、业务缓存与监控指标 |
| [`docs/security/security-hardening.md`](docs/security/security-hardening.md) | **安全加固**：独立数据库账号、集群内网边界、安全响应头与字段加密 |
| [`docs/deployment/local-development.md`](docs/deployment/local-development.md) | **Docker 本地依赖环境**：36 个服务、启动顺序、环境变量清单、重置数据库 |
| [`docs/deployment/kubernetes.md`](docs/deployment/kubernetes.md) | **镜像构建、Kubernetes 教学与发布顺序**：Dockerfile、镜像、容器、Pod 的关系，滚动发布、回滚与迁移清单 |
| [`docs/deployment/ci-cd.md`](docs/deployment/ci-cd.md) | **GitHub Actions 与 Dependabot 字典**，包括 CI 作业、构建产物、触发规则和依赖更新配置 |
| [`docs/deployment/public-repository.md`](docs/deployment/public-repository.md) | **公开仓库前检查**：代码来源、许可证、密钥清理、历史检查和 GitHub 可见性修改步骤 |
| [`docs/security/authentication.md`](docs/security/authentication.md) | **认证与鉴权**：职责分工、端到端流程、Token 设计、白名单与路由前缀、权限表、排查手册 |
| [`docs/data/mq.md`](docs/data/mq.md) | **消息队列（RabbitMQ）**：接线模型、八条硬规则、全量绑定现状矩阵、排查手册、新增事件 checklist |
| [`docs/services/search.md`](docs/services/search.md) | 搜索服务：ES 索引与查询、Canal 与 MQ 的分工、**首页热门搜索接口**、索引 mapping |
| [`docs/architecture/grpc.md`](docs/architecture/grpc.md) | gRPC：Stub 选型与 checked 异常、双 `UserContext`、通道配置、当前实现进度 |
| [`docs/data/database.md`](docs/data/database.md) | 数据库：14 个业务库的分工、表结构来源、Canal→ES 同步、ER 图 |
| [`docs/services/media.md`](docs/services/media.md) | 媒资模块：OSS V2 + VOD V2 分工、**播放地址契约（前端必读）**、上传流程、配置 |
| [`docs/security/crypto-algorithms.md`](docs/security/crypto-algorithms.md) | **密码学算法清单**：ES256（ECDSA P-256 + SHA-256）用在哪、RSA（RS256）用在哪、换算法的代价 |
| [`docs/deployment/ingress-tls.md`](docs/deployment/ingress-tls.md) | **公网入口 TLS**：需要什么、三条证书路线（Let's Encrypt / 已有证书 / 自签）、启用与验证、常见坑、离线演练 |
| [`docs/deployment/runtime-tuning.md`](docs/deployment/runtime-tuning.md) | **JVM 调优与 GraalVM**：JDK 25 AOT cache、每服务内存预算、`MaxRAMPercentage` 与 cgroup 感知、native image 的硬阻塞 |

---

## 许可

本项目采用 [MIT License](LICENSE) 开源。

Copyright (c) 2026 TJ Project contributors

本项目最初用于学习与技术研究，部分业务场景复刻自黑马程序员「天机学堂」课程项目；第三方依赖、课程素材与商标仍归各自权利人所有。

## 安全

漏洞报告方式与支持版本见 [SECURITY.md](SECURITY.md)。公开部署前请先完成 `docs/deployment/public-repository.md` 中的密钥轮换与历史清理。
