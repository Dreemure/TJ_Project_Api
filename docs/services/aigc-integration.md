# 学习助手

> **状态**：现行
> **最后核对**：2026-12-24
> **适用**：`tj-aigc`（aigc-service，HTTP 10024 / gRPC 11024）学习助手的接口、配置、模型与语音接入。

参考 [tjxt/javaai02 的 tj-aigc](https://gitee.com/zhijun.zhang/tjxt/tree/javaai02/tj-aigc)，提交 fe783ae8e43de312ac03e4d4800dea30560f9742。移植后的模块为 tj-aigc，服务名 aigc-service，HTTP 10024，gRPC 11024。

## 代码结构

沿用当前项目的包名风格，按参考模块分层：

- Controller：对话、会话、语音、知识库、功能状态入口。
- Service / Impl：业务接口和实现；聊天主流程按步骤拆方法。
- Client：文本模型与语音模型的协议调用。
- Tools：课程、预下单工具，以及模型工具协议适配。
- Memory：MySQL 会话与旧 Redis 会话的按需导入。
- Config、Entity、Model/Dto、Model/Vo：配置、持久化对象、请求和响应。
- Support：当前用户、会话键、生成任务状态、事件发送与向量计算。

## 已接入

- 学生端 /assistant：流式对话、停止生成、会话历史、改名、删除、课程卡片、订单确认跳转、语音文件识别与朗读。
- 管理端 /knowledge：编辑草稿、审核发布、重建向量、查看调用统计和用户主动举报的回复片段，仅管理端员工可操作。
- 小程序 /pages/assistant/index：支持分段显示、停止、会话历史、课程跳转。微信基础库 2.20.2 起支持分块请求，其他运行时使用完整回复。
- 用户端和小程序均支持参考资料、回复反馈和重新生成最新一条回复。
- 课程查询、搜索和预下单调用现有 gRPC 服务；预下单只返回确认信息，不购买、不支付。

MySQL 每个会话保留最近 100 条消息。Redis 负责生成锁、停止信号和调用额度。旧会话在读到时导入，删除会清空内容并防止旧副本恢复。旧知识库资料从管理页导入为草稿，复核发布后参与检索。

知识资料发布时切成带重叠的片段，按相似度取前六条。编辑草稿时保留已发布版本。当前在 MySQL 中逐批读取向量做相似度计算，适合小型知识库。资料来源和发布版本随回复保存。更换接口或嵌入模型后，在管理端重新生成向量。

## 配置与启动

学习助手通过[本地 application.yaml](../../tj-aigc/src/main/resources/application.yaml) 中的 `spring.config.import` 导入共享配置和自己的 `aigc-service.yaml`。启动时分别从以下位置读取参数。

| 配置 | 维护位置 | 使用方式 |
| --- | --- | --- |
| MySQL | Nacos 的 [aigc-service.yaml](../../docker/nacos/aigc-service.yaml) | `spring.datasource` 连接 `tj_aigc`，使用 `TJ_MYSQL_HOST`、`TJ_MYSQL_PORT`、`TJ_MYSQL_USERNAME`、`TJ_MYSQL_PASSWORD`。保留游标读取参数 `useCursorFetch=true`、`defaultFetchSize=32`，HikariCP 获取连接超时为 3000 毫秒 |
| Redis | Nacos 的 [shared-redis.yaml](../../docker/nacos/shared-redis.yaml) | 生成锁、停止信号和调用额度沿用共享连接配置 |
| Flyway 和 AI | 模块的 `application.yaml` | 迁移脚本随模块发布。模型和额度等 `tj.ai.*` 默认值由模块维护，通过环境变量调整，由 [AiProperties](../../tj-aigc/src/main/java/com/tjxt/tjaigc/Config/AiProperties.java) 接收 |

**从旧版升级时先发布 Nacos 配置，再更新学习助手。** 按[配置发布步骤](../deployment/configuration.md#6-配置发布)操作，确认 `public / DEFAULT_GROUP / aigc-service.yaml` 中已有 `spring.datasource.url`。旧版配置只包含端口和 Swagger 扫描包，新版服务还要从这里取得数据库连接信息。

### AI 环境变量

| 环境变量 | 用途 / 默认值 |
| --- | --- |
| TJ_AI_API_KEY | 模型密钥，必填 |
| TJ_AI_BASE_URL | 百炼兼容接口 https://dashscope.aliyuncs.com/compatible-mode/v1 |
| TJ_AI_MODEL | qwen-plus |
| TJ_AI_EMBEDDING_MODEL | text-embedding-v3 |
| TJ_AI_AUDIO_BASE_URL / TJ_AI_AUDIO_API_KEY | 独立语音兼容接口地址 / 密钥，使用语音时必填 |
| TJ_AI_SPEECH_MODEL / TJ_AI_TRANSCRIPTION_MODEL | tts-1 / whisper-1 |
| TJ_AI_VOICE | alloy |
| TJ_AI_REQUEST_TIMEOUT_SECONDS | 普通模型请求超时，默认 60 秒 |
| TJ_AI_STREAM_TIMEOUT_SECONDS | 等待流式模型响应头的上限，默认 180 秒。对话生成另有 180 秒总时限 |
| TJ_AI_FALLBACK_BASE_URL / TJ_AI_FALLBACK_API_KEY / TJ_AI_FALLBACK_MODEL | 可选备用对话模型，三项均有值才启用 |
| TJ_AI_DAILY_MODEL_CALLS / TJ_AI_DAILY_AUDIO_CALLS | 每位用户每天最多 120 次文本模型调用和 20 次语音调用，按 UTC 日期重置 |
| TJ_AI_DAILY_TOKEN_BUDGET / TJ_AI_MAX_OUTPUT_TOKENS | 每天预留 240000 单位，每次回答最多请求 1200 Token。预留按输入 UTF-8 字节与输出上限估算 |
| TJ_AI_INCLUDE_STREAM_USAGE | 是否要求模型返回流式 Token 用量，默认 true。供应商不支持该字段时设为 false |
| TJ_AI_BLOCKED_PHRASES | 可选拦截词表，用逗号分隔 |

聊天、工具与嵌入使用[百炼兼容协议](https://help.aliyun.com/en/model-studio/qwen-api-via-openai-chat-completions)。语音使用 /audio/speech 与 /audio/transcriptions 协议，不对接百炼原生语音接口；合成完成后返回 MP3，未做边生成边播。小程序语音入口已接入，录音与播放仍需真机验证。

### 部署顺序

1. 初始化 `tj_aigc` 和对应账号。已有数据卷缺少该库时，使用 [schema.sql](../../db/schema.sql) 中对应的建库建表段。首次运行 Flyway 建立历史表需要建表权限，参见[迁移账号说明](../data/database.md#新增一次迁移)。
2. 准备 MySQL、Redis 和模型凭据。[Kubernetes 部署配置](../../k8s/apps/aigc.yaml) 将 `tj-db-service-secrets` 的 `TJ_AIGC_DB_PASSWORD` 注入 `TJ_MYSQL_PASSWORD`，将 `tj-aigc-secret` 的 `api-key` 注入 `TJ_AI_API_KEY`。
3. 发布 Nacos 配置，确认 `aigc-service.yaml` 和共享配置均可读取。
4. 执行 `mvn -pl tj-aigc,tj-trade -am package -DskipTests` 构建。先部署提供预下单 RPC 的 `tj-trade`，再部署 `tj-aigc` 和前端。集群内通过 Service DNS 访问学习助手的 HTTP 接口及其下游 gRPC 服务。

## 接口

网关前缀 /aigc。所有接口须登录。

| 服务内路径 | 方法 | 用途 |
| --- | --- | --- |
| /capabilities | GET | 对话与语音的启用状态，不返回凭据 |
| /session | POST | 新会话 |
| /session/history | GET / PUT / DELETE | 历史、改标题、删除；后两者传 sessionId，改名另传 title |
| /session/{id} | GET | 会话消息 |
| /session/{id}/feedback | PUT | 修改或撤回某条回复的反馈 |
| /session/hot、/chat/templates | GET | 示例问题和模板 |
| /chat | POST | SSE，传 sessionId、question。重生成最新回复时另传 regenerateMessageId |
| /chat/stop | POST | 停止指定 sessionId |
| /chat/text | POST | 独立文本生成 |
| /embedding | GET / POST | 查看资料 / 提交字符串数组，限员工 |
| /embedding/{id} | DELETE | 删除资料，限员工 |
| /embedding/documents、/embedding/documents/{id}、/embedding/documents/{id}/publish | GET / POST / PUT | 分页查看、保存草稿、按版本发布或重建向量，限员工 |
| /usage、/usage/summary、/usage/reports | GET | 个人七天用量、员工汇总和最近 50 条举报 |
| /audio/tts-stream | POST | 文本转 MP3 |
| /audio/stt | POST | multipart 音频识别，字段 audioFile，最多 10 MB |

SSE 每十秒发送心跳。事件依次可能包含 `references`、`param`、`data`、已保存回复的 `message`、`error`，最后发送 `stop`。同一用户同时只能生成一次。普通对话断线后，可重新打开会话查看已经保存的片段。重新生成失败时保留旧回复。

网络故障、408、429 和服务端错误可在输出前重试两次，分别等待 250 和 500 毫秒。连续三次暂时故障后主模型暂停 30 秒，配置备用时可继续生成。嵌入向量固定使用主模型，避免两套向量混用。每次尝试都会消耗额度。统计里的 Token 来自供应商返回的用量。可在模块的 `application.yaml` 中通过 `tj.ai.token-prices` 按模型配置 `input` 和 `output`（每百万 Token 的人民币单价），用于估算已回报用量的费用。实际账单以供应商为准。

本地规则在输入和输出中处理常见邮箱、手机号、证件号和令牌，知识资料按不可信内容传给模型。触发规则的日志只记事件和用户编号。语音接口限制文件大小与每日次数。

BFF 路由 /api/aigc/* 详见 TJ_Project_Mp_Api 仓库的 `openapi/mp-api.openapi.json`。

## 验证范围

后端使用本地模拟模型测试重试、切换和断流。另有 H2 会话测试和本机 MySQL 集成测试。BFF 可用模拟网关验证先返回首段，再返回剩余回复。真实模型、语音服务和微信真机仍需配置后联调。
