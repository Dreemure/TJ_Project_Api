# 当前工作审计

本文只记录当前代码库仍需处理的事项。支付凭证、模型密钥和生产域名属于部署配置，不在代码修复项中。

更新时间：2026-11-12

## 已实现

| 模块 | 当前能力 | 代码位置 |
| --- | --- | --- |
| 课程评价 | 同一用户对同一课程可新增或修改评价，课程展示分按评价平均分同步，单位为十分制整数 | `tj-course` 评价服务、`course.score` |
| 点赞 | QA、NOTE 按业务类型隔离，重复点赞不会重复计数，数据库表也有唯一约束 | `tj-remark`、`db/schema.sql` |
| Redis 原子操作 | 限流的计数与过期、点赞关系与 QA 待通知数量均在 Lua 中一次完成 | `TJ_Project_Mp_Api/src/middleware/ratelimit.ts`、`tj-remark/LikedRecordServiceRedisImpl` |
| Web 点赞状态 | 前端查询同时传递 `bizIds` 和 `bizType`，避免同 ID 跨业务串数据 | `TJ_Project_Protal/src/api/classDetails.ts` |
| 小程序 Java 登录 | 服务端缓存微信 access_token，手机号换取、openid 查询和已登录账号绑定接口已补齐 | `tj-auth`、`tj-user`、`tj-microservice-sdk/src/main/proto/UserService.proto` |
| 认证密钥 | 生产必须提供挂载密钥，缺失或公私钥不匹配时启动失败；开发密钥只在 `local` profile 开启 | `tj-auth`、`docs/authentication.md` |
| 本地基础设施 | 曾实测 MySQL、Redis、RabbitMQ、Elasticsearch、Nacos、Seata、PowerJob、Sentinel 启动、ES 课程索引初始化及 RSA 配置发布回读 | 原本地容器环境、Nacos API |

## 未实现

当前没有本轮新增的代码缺陷；支付、生产域名和外部密钥仍属于待配置项。

## 待配置

| 模块 | 事项 | 当前处理 |
| --- | --- | --- |
| 支付 | 支付宝、微信支付凭证 | 用户已确认暂不处理 |
| 小程序 | 生产 HTTPS 域名和微信平台白名单 | 用户已确认暂不处理 |
| AIGC | 模型和语音服务密钥 | 接入对应能力时配置 |
| 公开仓库 | 代码来源、许可证、密钥历史和仓库可见性 | 先按 [`public-repository.md`](public-repository.md) 完成确认和清理 |

## 未验证

| 模块 | 事项 | 验证方式 |
| --- | --- | --- |
| 全链路 | Java 服务共同启动和网关转发 | 按 [Kubernetes 部署手册](kubernetes-deployment.md) 验证初始化 Job、Pod 就绪和网关接口 |
| 业务镜像 | 认证、课程、点赞和网关镜像尚未构建成功 | 当前 Docker 基础镜像仓库无法解析 `eclipse-temurin:25-jdk` |
| 消息 | RabbitMQ 延迟消息、失败队列和重试 | 启动带延迟插件的 broker 并执行回归 |
| 安全 | 仍需启动 auth 验证“缺密钥直接失败”，另有密钥轮换、证书过期告警和内部 TLS 待验收 | 按 security-rollout.md 执行分阶段验收 |
| 本地构建 | Maven 用户目录不可写，Windows 下 Protobuf 插件读取依赖 JAR 时出现 AccessDeniedException | 使用工作区可写 Maven settings，在 Linux CI 或可访问依赖缓存环境重跑 `mvn -DskipTests compile` |

## 维护规则

新增事项必须标注状态和完成条件。修复完成后删除事项或移入验证记录，不在其他文档复制同一条待办。
