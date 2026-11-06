# 学习助手

参考 [tjxt/javaai02 的 tj-aigc](https://gitee.com/zhijun.zhang/tjxt/tree/javaai02/tj-aigc)，提交 fe783ae8e43de312ac03e4d4800dea30560f9742。移植后的模块为 tj-aigc，服务名 aigc-service，HTTP 10024，gRPC 11024。

## 代码结构

沿用当前项目的包名风格，按参考模块分层：

- Controller：对话、会话、语音、知识库、功能状态入口。
- Service / Impl：业务接口和实现；聊天主流程按步骤拆方法。
- Client：文本模型与语音模型的协议调用。
- Tools：课程、预下单工具，以及模型工具协议适配。
- Memory：Redis 会话与历史索引。
- Config、Entity、Model/Dto、Model/Vo：配置、持久化对象、请求和响应。
- Support：当前用户、会话键、生成任务状态、事件发送与向量计算。

## 已接入

- 学生端 /assistant：流式对话、停止生成、会话历史、改名、删除、课程卡片、订单确认跳转、语音文件识别与朗读。
- 管理端 /knowledge：添加、查看、删除知识库资料，仅管理端员工可操作。
- 小程序 /pages/assistant/index：通过 BFF 提问、停止、历史会话、改名、删除与课程跳转；以完整回复展示，不使用 Web 的 SSE。
- 课程查询、搜索和预下单调用现有 gRPC 服务；预下单只返回确认信息，不购买、不支付。

原版 Boot 3、Feign 和 Spring AI starter 已替换为当前 SDK 与兼容协议客户端。工具调用承担课程查询、推荐及购买意向分流，不依赖原版 Agent 类。聊天记忆统一保存 Redis，保留最近 100 条消息，30 天过期；知识库保存文本和向量，最多 500 条，检索前六条相似度不低于 0.6 的资料。更换嵌入模型后需重新导入资料。

## 配置与启动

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
| TJ_AI_STREAM_TIMEOUT_SECONDS | 流式模型连接超时，默认 180 秒 |

聊天、工具与嵌入使用[百炼兼容协议](https://help.aliyun.com/en/model-studio/qwen-api-via-openai-chat-completions)。语音使用 /audio/speech 与 /audio/transcriptions 协议，不对接百炼原生语音接口；合成完成后返回 MP3，未做边生成边播。小程序语音入口已接入，录音与播放仍需真机验证。

1. 配置模型密钥和 Redis，发布 docker/nacos 下更新后的配置，包含 aigc-service.yaml、gateway-service.yaml 和 shared-spring.yaml。
2. 先部署新增预下单 RPC 的 tj-trade，再部署 tj-aigc 和前端。
3. Maven：mvn -pl tj-aigc,tj-trade -am package -DskipTests。Compose 已包含 tj-aigc。
4. 安全部署需重新生成内部证书与 K8s TLS Secret，新服务证书 CN 为 aigc-service。Course、Search、Trade 的调用白名单已补齐。
5. K8s 读取 tj-aigc-secret 的 api-key；其他模型参数可通过环境变量或 Nacos 覆盖。真实密钥不写入仓库。

## 接口

网关前缀 /aigc。所有接口须登录。

| 服务内路径 | 方法 | 用途 |
| --- | --- | --- |
| /capabilities | GET | 对话与语音的启用状态，不返回凭据 |
| /session | POST | 新会话 |
| /session/history | GET / PUT / DELETE | 历史、改标题、删除；后两者传 sessionId，改名另传 title |
| /session/{id} | GET | 会话消息 |
| /session/hot、/chat/templates | GET | 示例问题和模板 |
| /chat | POST | SSE，JSON 请求体包含 sessionId、question |
| /chat/stop | POST | 停止指定 sessionId |
| /chat/text | POST | 独立文本生成 |
| /embedding | GET / POST | 查看资料 / 提交字符串数组，限员工 |
| /embedding/{id} | DELETE | 删除资料，限员工 |
| /audio/tts-stream | POST | 文本转 MP3 |
| /audio/stt | POST | multipart 音频识别，字段 audioFile，最多 10 MB |

SSE 的 data 为 JSON，eventType 是 data、param、error 或 stop，eventData 为正文或工具结果。同一会话同时只能生成一次；停止、断连和超时会中止任务并保留已输出内容。改名、删除与生成使用同一把会话锁。异步线程写入并清理两套用户上下文。

BFF 路由 /api/aigc/* 详见 [OpenAPI](../../TJ_Project_Mp_Api/openapi/mp-api.openapi.json)。

## 验证范围

已通过模型协议模拟、会话隔离、权限和 Spring 启动测试；Portal/Admin 的单元测试、检查、类型检查和构建；浏览器模拟 SSE 的课程与确认订单链路；BFF 类型及 OpenAPI 检查；微信小程序构建。

未使用真实密钥调用模型或语音，也未启动整套中间件联调。小程序完整类型检查仍有 uview-pro 第三方源码错误，新增页面未报类型错误。
