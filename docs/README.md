# 文档索引（TJ_Project_Api）

主 [`README.md`](../README.md) 只保留「是什么 / 怎么跑起来 / 有哪些服务 / 有哪些命令」。
**任何深入内容都在本目录**，按主题一份文档，避免 README 变成几千行流水账。

| 文档 | 讲什么 | 什么时候读 |
| :--- | :--- | :--- |
| [architecture.md](architecture.md) | 整体架构：模块结构与依赖方向、一次请求的完整链路、包结构约定、全局踩坑点（security 必须自己声明、两个 UserContext 等） | **上手前**必读 |
| [cache.md](cache.md) | **Redis 缓存策略**：统一组件、TTL 抖动、空值墓碑、并发重建、精确失效与监控指标 | 新增读缓存 / 排查命中率与陈旧数据时 |
| [security-hardening.md](security-hardening.md) | **安全加固**：数据库最小权限、mTLS/CN 授权、CRL、CSP、安全头、字段与缓存加密 | 启动安全拓扑 / 轮换证书与密钥时 |
| [local-development.md](local-development.md) | **Docker 本地环境**：36 个 compose 服务清单、启动顺序、jar 与 `.dockerignore` 的关系、环境变量清单、重置数据库、已知配置不一致 | 第一次把环境跑起来时 |
| [kubernetes-deployment.md](kubernetes-deployment.md) | **Kubernetes 全量部署**：14 个后端、Portal/Admin、全部中间件与观测组件、三阶段部署、数据迁移和验收 | 把整套项目迁入 K8s 时 |
| [github-actions-artifacts.md](github-actions-artifacts.md) | **GitHub Actions 存储配额**：Artifact 上传失败、账户级配额清理、日志兜底与可选上传策略 | CI 出现 `Artifact storage quota has been hit` 时 |
| [MP BFF 架构](../TJ_Project_Mp_Api/docs/architecture.md) | **小程序 BFF**：微信身份、双层 token、Java 网关调用、数据所有权与 OpenAPI | 改小程序接口时 |
| [configuration.md](configuration.md) | **Nacos 配置体系**：18 个文件的分工、优先级、`shared-*` 该放什么不该放什么、接口文档开关、配置发布脚本的行为 | 改配置 / 加服务时 |
| [authentication.md](authentication.md) | **认证与鉴权**：gateway/auth/SDK 三方职责、端到端流程、Token 设计（RS256 与 claim）、白名单与路由前缀、权限表匹配规则、排查手册 | 接鉴权 / 排查 401、403 时 |
| [mq.md](mq.md) | **消息队列（RabbitMQ）**：接线模型、**八条硬规则**、19 条出站绑定的现状矩阵、七条链路的细节、排查手册、新增事件 checklist、扫描件见 §7 | 加 MQ 事件 / 消息不通时 |
| [search.md](search.md) | **搜索服务（tj-search）**：ES 索引与查询、Canal 与 MQ 的分工、**首页热门搜索接口**（口径与配置项）、索引 mapping 为什么必须手工建 | 改搜索 / 推荐 / 热搜时 |
| [grpc.md](grpc.md) | gRPC：`BlockingV2Stub` 带来的 checked 异常坑、11 个通道、**两个 UserContext 别混**、用户身份透传的两种格式、实现进度表 | 写服务间调用 / 编译不过时 |
| [database.md](database.md) | 数据库：13 个库的表数与来源、四个"重建库"的风险、Canal 与 MQ 的分工、`course` 索引为什么必须手工建 | 改表结构 / 排查搜索索引时 |
| [media.md](media.md) | 媒资模块：OSS V2 + VOD V2 云能力分工、**播放地址契约（前端对接必读）**、上传流程、配置、已知边界 | 对接视频 / 上传时 |
| [internal-tls.md](internal-tls.md) | 内部传输安全：现状风险清单、端口收敛、内部 TLS、mTLS 落地步骤 | 准备上生产时 |
| [security-rollout.md](security-rollout.md) | **内部加密落地方案**：分阶段步骤与验收（含正反验证）、端口收敛（`!reset []` 的坑）、未决项；请求签名的"当年为什么没做"与**后来怎么做上了** | 做内部加密时**先读这份** |
| [request-signing.md](request-signing.md) | **请求签名协议（ES256 / DPoP 风格）**：规范字符串、P1363 编码、防重放、密钥登记；**为什么不签 body**（RFC 9449 的依据）、为什么小程序不走这套 | 接签名 / 排查验签失败时 |
| [sentinel-rate-limiting.md](sentinel-rate-limiting.md) | **网关限流（Sentinel）**：为什么用它而不是 RequestRateLimiter、规则设计与阈值依据、**两个"只有实测才会暴露"的依赖坑**（缺 starter 静默失效、缺 datasource-nacos 启动失败）、429 的映射、实测输出 | 改限流规则 / 排查限流不生效时 |
| [security-audit.md](security-audit.md) | **mTLS 与安全基线审计**：当前已完成项、改造前后对照、**mTLS 与 CN 授权的实测证据**（alert 116）、仍待生产化的边界 | 上生产前 / 做内部加密时 |
| [security-posture.md](security-posture.md) | **整套防护对照企业基线的评价**：当前状态、改造前历史评分、仍保留的生产化 backlog | 想了解"我们离生产标准还差多远"时 |
| [miniapp-login.md](miniapp-login.md) | **小程序登录（Java 侧实现，保留作学习参考）**：两条链路的实现状态、**为什么手机号解密与 openid 登录都差最后一步**、微信错误码对照、与 Elysia 实现的差异 | 参考"微服务体系里怎么接微信登录"时 |
| [jvm-tuning.md](jvm-tuning.md) | **JVM 调优**：JDK 25 AOT cache 的生成与加载、每服务内存预算与堆占比、cgroup 感知 | 调启动 / 内存 / 排查 OOMKilled 时 |
| [graalvm.md](graalvm.md) | **GraalVM 使用与可行性**：JDK AOT cache vs native image、本项目的硬阻塞（MyBatis-Plus 无 native 元数据） | 想上 GraalVM native 时**先读结论** |
| [rollout.md](rollout.md) | 发布顺序：契约演进与滚动发布、顺序反了会怎样、回滚、检查清单 | 发版前 |

---

## 写文档的约定

1. **一份文档一个主题**，跨主题用链接，不要复制粘贴 —— 复制出来的第二份一定会过期。
   典型：MQ 绑定矩阵只放在 `mq.md`，别处一律链接过去。
2. **讲"为什么"不只是"是什么"**：`<option>` 的取值表谁都能读代码/配置，
   文档的价值在于记录"为什么不是另一种写法"。
3. **踩过的坑要写进来，并注明症状**：排查的人是按**现象**找答案的，不是按结论。
   所以每份文档末尾都应有"排查手册"。
4. **区分"已验证"与"待确认"**：不确定的结论要么去验证，要么显式标注为待确认，
   不要写成断言 —— 一份自信但过时的文档比没有文档更糟
   （`mq.md` 历史上就有一版把已经接通的链路写成"断"，见该文件 §3 末尾的说明）。
5. 代码/配置引用带上 `文件:行号`，方便跳转与复核。
