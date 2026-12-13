# 当前工作审计

> **状态**：历史记录（阶段性工作审计，只读）
> **最后核对**：2026-12-13
> **适用**：2026-11-26 阶段性工作审计的归档，仅作历史参考，不随代码更新。

本文只记录当前代码库仍需处理的事项。支付凭证、模型密钥和生产域名属于部署配置，不在代码修复项中。

更新时间：2026-11-26

## 已实现

| 模块 | 当前能力 | 代码位置 |
| --- | --- | --- |
| 课程评价 | 同一用户对同一课程可新增或修改评价，课程展示分按评价平均分同步，单位为十分制整数 | `tj-course` 评价服务、`course.score` |
| 点赞 | QA、NOTE 按业务类型隔离，重复点赞不会重复计数，数据库表也有唯一约束 | `tj-remark`、`db/schema.sql` |
| Redis 原子操作 | 限流的计数与过期、点赞关系与 QA 待通知数量均在 Lua 中一次完成 | `TJ_Project_Mp_Api/src/middleware/ratelimit.ts`、`tj-remark/LikedRecordServiceRedisImpl` |
| Web 点赞状态 | 前端查询同时传递 `bizIds` 和 `bizType`，避免同 ID 跨业务串数据 | `TJ_Project_Protal/src/api/classDetails.ts` |
| 小程序 Java 登录 | 服务端缓存微信 access_token，手机号换取、openid 查询和已登录账号绑定接口已补齐 | `tj-auth`、`tj-user`、`tj-microservice-sdk/src/main/proto/UserService.proto` |
| 认证密钥 | 生产必须提供挂载密钥，缺失或公私钥不匹配时启动失败；开发密钥只在 `local` profile 开启 | `tj-auth`、`docs/security/authentication.md` |
| 本地基础设施 | 曾实测 MySQL、Redis、RabbitMQ、Elasticsearch、Nacos、Seata、PowerJob、Sentinel 启动、ES 课程索引初始化及 RSA 配置发布回读 | 原本地容器环境、Nacos API |

## 未实现

当前没有本轮新增的代码缺陷；支付、生产域名和外部密钥仍属于待配置项。

## 待配置

| 模块 | 事项 | 当前处理 |
| --- | --- | --- |
| 支付 | 支付宝、微信支付凭证 | 用户已确认暂不处理 |
| 小程序 | 生产 HTTPS 域名和微信平台白名单 | 用户已确认暂不处理 |
| AIGC | 模型和语音服务密钥 | 接入对应能力时配置 |
| 公开仓库 | 代码来源、许可证、密钥历史和仓库可见性 | 先按 [`public-repository.md`](../deployment/public-repository.md) 完成确认和清理 |

## 未做形式化验收（不影响日常使用）

这套东西日常是跑得通的：15 个服务共同启动、经网关把主流程走一遍是常态。
下面这些只是"没有写成正式用例 / 没有单独回归 / 受本机环境限制"的项，不是已知缺陷。

| 模块 | 事项 | 说明 |
| --- | --- | --- |
| 部署 | Kubernetes 整套部署（初始化 Job、Pod 就绪、网关接口） | 本地与 Compose 已跑通；K8s 侧没按部署手册完整走一遍 |
| 消息 | RabbitMQ 延迟消息、失败队列和重试 | 主流程消息收发随日常运行覆盖；失败重试分支没有单独回归 |
| 安全 | auth 在缺 JWT 密钥时立即失败 | 代码有校验，没做过正式负向验证；内部 TLS 已删除，不再验收 |
| 环境 | 业务镜像构建、Windows 下的 Maven 构建 | 基础镜像拉取与用户目录权限问题，换环境即可，不是代码问题 |

## 维护规则

新增事项必须标注状态和完成条件。修复完成后删除事项或移入验证记录，不在其他文档复制同一条待办。
