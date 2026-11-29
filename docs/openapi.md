# Java 网关 OpenAPI

[下载 OpenAPI 3.1 JSON](../openapi/tj-api.openapi.json)。可把文件导入支持 OpenAPI 的接口工具。默认请求地址是 `http://localhost:10010`，服务器部署时将其换成实际的 API 域名。

路径包含网关前缀，例如 `GET /search/v2/courses/portal`。大多数业务接口需要 `Authorization: Bearer <access-token>`，学生端和管理端使用各自的登录接口。续期使用登录时设置的 `refresh` 或 `admin-refresh` HttpOnly Cookie。普通 JSON 接口使用 `code`、`msg`、`data` 和 `requestId` 响应结构。学习助手使用 SSE 和音频的接口保留各自的媒体类型。

此文件覆盖默认学习集群已启用的 Java 服务。支付服务默认关闭，有渠道配置并启用支付服务后可以重新导出。服务内 gRPC 和小程序 BFF 有独立契约。

## 更新文档

先部署当前版本，再用 Node.js 运行下列命令。导出器从集群内运行的 Springdoc 获取接口和 DTO，再根据网关配置添加路径前缀、白名单和鉴权定义。

~~~powershell
node scripts/export-openapi.mjs <context-name>
~~~

省略上下文时使用 kubectl 当前上下文，默认命名空间为 `tj`。脚本需要读取 Deployment、Service 以及在网关 Pod 中执行命令的权限。导出器在网关 Pod 中使用内部 HTTP 请求各服务的 `/v3/api-docs`。
