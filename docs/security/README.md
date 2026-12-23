# 安全文档

本目录只放**安全主题**的说明：认证与鉴权、请求签名（DPoP）、密码学算法与密钥、JWT 密钥轮换、小程序登录、安全基线审计、加固清单、Spring Security 实现现状。源码、配置与部署清单留在仓库对应目录（`tj-gateway/`、`tj-auth/`、`tj-common/`、`tj-microservice-sdk/`、`docker/nacos/`、`k8s/`、`scripts/`），这里不复制；架构背景、部署步骤与编码规范分别见 [架构](../architecture/)、[部署](../deployment/)、[规范](../guides/)。

原 `miniapp-login.md` 已于 2026-12-13 并入 [authentication.md 的「小程序登录」一节](authentication.md#小程序登录)，旧链接请改指该锚点。

## 文档

| 文档 | 内容 | 状态 | 最后核对 |
| --- | --- | --- | --- |
| [authentication.md](authentication.md) | 网关 / auth / SDK 的认证与鉴权链路、token 设计、配置、排查；文末含小程序 Java 登录入口 | 现行 | 2026-12-13 |
| [request-signing.md](request-signing.md) | 门户与管理端 → Java 网关的 DPoP 请求签名协议、服务端校验、与 RFC 9449 的差异 | 现行 | 2026-12-13 |
| [crypto-algorithms.md](crypto-algorithms.md) | ES256 / RS256 的分层与命名、签名流程、JWK/JWKS、密钥文件结构 | 现行 | 2026-12-13 |
| [key-rotation.md](key-rotation.md) | auth-service RS256 密钥的手工轮换演练、双钥窗口、回滚与检查清单 | 现行 | 2026-12-13 |
| [spring-security-impl.md](spring-security-impl.md) | Spring Security 实现现状、三档结论、上线前 checklist | 现行 | 2026-12-13 |
| [security-hardening.md](security-hardening.md) | 现行加固清单：数据库最小权限、字段加密、安全响应头、ES 基础认证、整体评价 | 现行 | 2026-12-13 |
| [security-audit.md](security-audit.md) | 历史安全基线审计记录、平台硬限制、对象级授权复审、审计落库现状 | 历史记录（审计基线，只读） | 2026-12-13 |

## 维护约定

### 状态图例

| 状态 | 含义 |
| --- | --- |
| 现行 | 内容与当前代码、配置一致，可按文档直接操作 |
| 部分过时 | 主体仍可用，但个别章节、示例或默认值与当前仓库不一致，使用前先核对源码与配置 |
| 历史记录 | 某一时点的归档，只读；不随代码更新，不作为当前状态依据 |

### 敏感信息

- 不写真实凭据、私钥、完整 token、手机号、openid/unionid、可复用的生产地址；示例统一用占位符（如 `<access token>`、`<密码>`）。
- 密钥只写来源与路径（`file:`、Secret 名、环境变量名），不贴 PEM 内容。
- 引用命令时保留原参数与阈值；涉及生产或集群的操作必须注明先走变更评审。

### 更新规则

- 修改代码、配置或清单后，同步更新对应文档的「最后核对」日期与状态；跨目录的结论只在对应主题文档里写，不在多处复制。
- 同一事实只在一处展开：算法与命名在 `crypto-algorithms.md`，轮换操作在 `key-rotation.md`，实现现状在 `spring-security-impl.md`，加固清单在 `security-hardening.md`，历史审计记录在 `security-audit.md`，其余用链接。
- 事实、命令、URL、阈值以仓库实际文件为准；未经验证的内容不要写成已验证。
- 相对链接按当前文件位置书写；删除或移动文档时全仓搜索引用（含代码注释、Nacos 配置注释），把旧路径改为新路径或锚点，不留死链。
- 「历史记录」文档只做归档，不再新增事项；新的安全事项写入对应的现行文档。

### 相关目录

- [docs/README.md](../README.md)：全库文档索引。
- [架构](../architecture/)：架构总览、CQRS、gRPC、限流。
- [数据](../data/)：数据库、缓存、MQ、事件与 Outbox。
- [部署](../deployment/)：本地开发、Kubernetes、入口 TLS、配置与 CI/CD。
- [运维](../operations/README.md)：日志栈、错误上报、OpenAPI、工作审计。
- [服务](../services/README.md)：学习助手、媒资、搜索等服务文档。
- [规范](../guides/)：文档规范、Spring 注解、Lombok 约定、函数式写法。
- `scripts/`、`k8s/`、`docker/nacos/`：本文引用的密钥脚本、Secret、网络策略与配置。
- `TJ_Project_Mp_Api`（独立仓库）：小程序 BFF 与实际小程序登录链路。
