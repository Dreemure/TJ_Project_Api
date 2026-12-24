# 后端文档

> **状态**：现行
> **最后核对**：2026-12-24
> **适用**：Java 后端（TJ_Project_Api）的开发、部署、运维与安全审计入口。

文档按类型分目录，每个目录都有自己的 `README.md` 索引。先在本页找主题，再进子目录；子目录索引里有每篇文档的状态和最后核对日期。

## 状态图例

| 状态 | 含义 |
| --- | --- |
| 现行 | 与当前代码/配置一致，可以直接照做 |
| 部分过时 | 主体仍然有效，但标注处与现状有出入，改动前先核对 |
| 历史记录 | 记录当时的结论和决定，当前做法请查现行文档 |
| 预留方案 | 未启用或未验收，只能当设计参考 |

代码、配置与生成脚本是最终事实来源。文档与它们冲突时，先改文档；涉及表结构、配置键、事件绑定时，以以下检查为准：

- `node scripts/check-docs-drift.mjs --model-only`：比较 `schema.sql` 与 DBML 的表结构。有差异时 CI 构建失败。
- `node scripts/check-docs-drift.mjs`：再对账 OpenAPI 与实现（只报告）。
- `node scripts/check-config-drift.mjs --strict` 逐项比对本地配置与 Nacos 的配置键，发现未列入白名单的差异时以失败状态退出。
- `node scripts/generate-flyway-baselines.mjs --check`：V1 基线是否与 `schema.sql` 一致。
- `node scripts/check-docs-links.mjs`：文档相对链接与页内锚点是否存在。

## 文档地图

### architecture/ — 系统结构

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [overview.md](architecture/overview.md) | 服务拆分、模块、端口与调用关系 | 部分过时（§4 未覆盖 tj-aigc 端口） |
| [cqrs.md](architecture/cqrs.md) | 轻量级 CQRS 的写读路径与边界 | 现行 |
| [grpc.md](architecture/grpc.md) | gRPC 通道、超时、错误映射与配置 | 现行 |
| [resilience.md](architecture/resilience.md) | Sentinel 限流、熔断、降级 | 现行 |

### data/ — 数据与消息

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [database.md](data/database.md) | 14 个业务库、表关系、迁移纪律 | 现行 |
| [cache.md](data/cache.md) | Redis 缓存键、TTL、防击穿 | 现行 |
| [mq.md](data/mq.md) | RabbitMQ 拓扑、Stream 绑定、重试与死信 | 现行 |
| [events.md](data/events.md) | 业务事件目录与消费方 | 现行 |
| [outbox.md](data/outbox.md) | 事务性 outbox、relay、死信与幂等 | 现行 |
| [seata.md](data/seata.md) | Seata AT 接入、跨库事务边界与验收 | 现行（AT 已接入 4 个客户端） |
| [rocketmq-evaluation.md](data/rocketmq-evaluation.md) | RocketMQ 评估结论（暂不迁移） | 历史记录 |

### security/ — 认证与安全

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [authentication.md](security/authentication.md) | 登录、JWT、JWK、小程序登录 | 现行 |
| [request-signing.md](security/request-signing.md) | DPoP 风格请求签名与防重放 | 现行 |
| [crypto-algorithms.md](security/crypto-algorithms.md) | ES256/RS256/RSA 概念与缩写 | 现行 |
| [key-rotation.md](security/key-rotation.md) | 签名密钥与 JWKS 轮换演练 | 现行 |
| [spring-security-impl.md](security/spring-security-impl.md) | Spring Security 过滤器链与权限码 | 现行 |
| [security-hardening.md](security/security-hardening.md) | 上线前安全加固清单 | 现行 |
| [security-audit.md](security/security-audit.md) | 历史安全审计记录 | 历史记录 |

### deployment/ — 部署与运行

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [kubernetes.md](deployment/kubernetes.md) | 集群部署、发布顺序、回滚、迁移清单 | 现行 |
| [ingress-tls.md](deployment/ingress-tls.md) | 入口 TLS 证书与三条落地方案 | 现行 |
| [ci-cd.md](deployment/ci-cd.md) | GitHub Actions、产物与工作流参考 | 现行 |
| [configuration.md](deployment/configuration.md) | 本地 YAML、Nacos 和自动配置如何分工，共享配置如何生效 | 现行 |
| [runtime-tuning.md](deployment/runtime-tuning.md) | JVM 调优与 GraalVM 原生镜像 | 现行 |
| [local-development.md](deployment/local-development.md) | 本地开发与集群更新流程 | 现行 |
| [public-repository.md](deployment/public-repository.md) | 公开仓库前的敏感信息检查 | 现行 |

### operations/ — 运维与可观测

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [logging.md](operations/logging.md) | 日志栈：Loki + Fluent Bit + Grafana | 部分过时（集群落地未验收） |
| [client-error.md](operations/client-error.md) | 前端错误上报、限流与保留期 | 现行 |
| [openapi.md](operations/openapi.md) | OpenAPI 生成方式与对账差异 | 现行 |
| [work-audit.md](operations/work-audit.md) | 阶段性工作审计 | 历史记录 |

### guides/ — 开发规范

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [lombok-conventions.md](guides/lombok-conventions.md) | Lombok 注解使用约定 | 现行 |
| [spring-annotations.md](guides/spring-annotations.md) | Spring 注解速查、公共自动配置类与 Bean 的登记过程 | 现行 |
| [functional-programming.md](guides/functional-programming.md) | 函数式写法与边界 | 现行 |
| [documentation.md](guides/documentation.md) | 文档规范：状态头、索引、命名 | 现行 |
| [testing-and-mock.md](guides/testing-and-mock.md) | Mock 范式、测试分层、套件清单与校验命令 | 现行 |
| [layering-and-models.md](guides/layering-and-models.md) | PO/DAO/BO/DTO/VO 在本项目的落点，BO 职责在 Service | 现行 |
| [transactions-and-idempotency.md](guides/transactions-and-idempotency.md) | 何时要事务、手动事务与幂等：判据 + 项目实例 | 现行 |

### services/ — 业务服务专题

| 文档 | 内容 | 状态 |
| --- | --- | --- |
| [search.md](services/search.md) | Elasticsearch 课程搜索与索引同步 | 现行 |
| [media.md](services/media.md) | 媒资上传、存储与转码 | 部分过时（§5 示例默认值待对齐） |
| [aigc-integration.md](services/aigc-integration.md) | AIGC 接入、模型与限流配置 | 现行 |

## 维护约定

1. **新增文档**：放到对应主题目录；H1 下加三行状态头（状态 / 最后核对 / 适用）；在该目录 `README.md` 的索引表补一行。
2. **更新文档**：改代码、配置、命令或阈值时同步改文档，并把“最后核对”改成实际日期；不要只改正文不改日期。
3. **合并优先**：同一主题已有文档时，补进原文档并留小节；只有主题确实独立才新建文件。
4. **过时处理**：不再维护但仍有参考价值的标“历史记录”，保留在原目录；被新文档完全取代的，合并后删除旧文件并在索引里说明去向。
5. **链接检查**：提交前跑 `node scripts/check-docs-links.mjs`；CI 在 build job 里也会检查。

已合并的旧文件（避免再按旧路径找）：

| 旧路径 | 现在的位置 |
| --- | --- |
| `kubernetes-summary.md` / `kubernetes-next-steps.md` / `rollout.md` | [deployment/kubernetes.md](deployment/kubernetes.md) |
| `github-actions-artifacts.md` / `github-actions-reference.md` / `ci-cd-deployment.md` | [deployment/ci-cd.md](deployment/ci-cd.md) |
| `graalvm.md` / `jvm-tuning.md` | [deployment/runtime-tuning.md](deployment/runtime-tuning.md) |
| `seata-business-strategy.md` | [data/seata.md](data/seata.md) |
| `miniapp-login.md` | [security/authentication.md](security/authentication.md#小程序登录) |
| `documentation-standard.md` | [guides/documentation.md](guides/documentation.md) |
| `sentinel-rate-limiting.md` | [architecture/resilience.md](architecture/resilience.md) |
