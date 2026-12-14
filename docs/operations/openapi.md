# Java 网关 OpenAPI

> **状态**：现行
> **最后核对**：2026-12-14
> **适用**：Java 网关 OpenAPI 快照的下载、HTTP QUERY 规划、导出与对账流程。
>
> **生成方式与当前状态**：`paths` 基线由 `scripts/export-openapi.mjs` 从运行中的集群经 Springdoc 导出，并已按当前代码手工补齐最新接口与支付服务路径（`node scripts/check-docs-drift.mjs` 完整对账 0 差异）；CI 中接口对账仍按 `--report-only` 只报告不阻断。

[下载 OpenAPI 3.1 JSON](../../openapi/tj-api.openapi.json)。可把文件导入支持 OpenAPI 的接口工具。默认请求地址是 `http://localhost:10010`，服务器部署时将其换成实际的 API 域名。

路径包含网关前缀，例如 `GET /search/v2/courses/portal`。大多数业务接口需要 `Authorization: Bearer <access-token>`，学生端和管理端使用各自的登录接口。续期使用登录时设置的 `refresh` 或 `admin-refresh` HttpOnly Cookie。普通 JSON 接口使用 `code`、`msg`、`data` 和 `requestId` 响应结构。学习助手使用 SSE 和音频的接口保留各自的媒体类型。

此文件覆盖全部 Java 网关路由服务（含可选支付服务 `pay-service`，默认学习集群部署时该服务默认关闭，启用渠道配置后可直接联调或重新导出）。服务内 gRPC 和小程序 BFF 有独立契约。

## HTTP QUERY（后续采用）

`QUERY` 是一种可以携带请求体的 HTTP 方法，适合用 JSON 传递多选条件、区间和排序规则。按 HTTP 语义，调用方只请求读取结果，重试同一请求不会重复产生业务写入。简单筛选仍可用 `GET /search/v2/courses/portal?keyword=Java`。 [RFC 10008](https://www.rfc-editor.org/rfc/rfc10008.html)

项目当前的 Spring Boot 4.1.3 默认使用 Spring Framework 7.0.11。原生的 `@RequestMapping(method = RequestMethod.QUERY)` 从 Spring Framework 7.1 开始支持，Spring Boot 4.2 已包含它。下面是以后新增课程筛选时的请求示意，接口尚未发布。 [项目 POM](../../pom.xml#L7) · [Boot 4.1.3 依赖版本](https://github.com/spring-projects/spring-boot/releases/tag/v4.1.3) · [Boot 4.2 依赖版本](https://github.com/spring-projects/spring-boot/wiki/Spring-Boot-4.2-Release-Notes#dependency-upgrades) · [Spring Framework QUERY 用法](https://github.com/spring-projects/spring-framework/wiki/Spring-Framework-7.1-Release-Notes#http-query-support)

~~~powershell
'{"keyword":"Java","categoryIds":[101,102],"pageNo":1,"pageSize":20}' |
    curl.exe --request QUERY --json '@-' 'http://localhost:10010/search/v2/courses/portal'
~~~

启用时按以下顺序检查。

1. 确认 Spring Boot、Spring Cloud 和 Spring Cloud Alibaba 的版本相容。Controller 用 `RequestMethod.QUERY` 和 `@RequestBody` 接收条件，复用现有查询服务，并校验分页及筛选参数。
2. 先请求服务直连地址，再经 Java 网关发送同一个 `QUERY`，确认请求体、鉴权和请求签名能按接口约定处理。浏览器跨域调用还要验证 `OPTIONS` 预检允许 `QUERY`。当前两份网关配置的 `allowed-methods` 都需要在启用时补上它。 [Docker 网关配置](../../docker/nacos/gateway-service.yaml#L157) · [Kubernetes 网关配置](../../k8s/infra/nacos-config-source.yaml#L624)
3. 当前导出器和接口文件使用 OpenAPI 3.1。正式发布 `QUERY` 接口时，同步确认 Springdoc、导出器和客户端工具能处理 OpenAPI 3.2 的 `query` 操作，再重新导出并检查客户端能实际发出该方法。 [当前导出器](../../scripts/export-openapi.mjs) · [OpenAPI 3.2 Path Item](https://spec.openapis.org/oas/v3.2.0.html#path-item-object)

## 更新文档

先部署当前版本，再用 Node.js 运行下列命令。导出器从集群内运行的 Springdoc 获取接口和 DTO，再根据网关配置添加路径前缀、白名单和鉴权定义。

~~~powershell
node scripts/export-openapi.mjs <context-name>
~~~

省略上下文时使用 kubectl 当前上下文，默认命名空间为 `tj`。脚本需要读取 Deployment、Service 以及在网关 Pod 中执行命令的权限。导出器在网关 Pod 中使用内部 HTTP 请求各服务的 `/v3/api-docs`。

## 对账

可用 `node scripts/check-docs-drift.mjs` 对账：只读核对 `db/schema.sql` 的表和列与 `db/ER/*.dbml`，以及各模块 Controller 的映射与 [OpenAPI JSON](../../openapi/tj-api.openapi.json) 的 `paths`。有差异时退出码为 1，`--report-only` 只报告并退出 0，`--json` 输出机器可读结果；标了 `@Hidden` 的接口不参与对比。脚本只报告差异，不改 sql、dbml、代码或文档。

| 阶段 | 命令 | CI 里的角色 |
| :--- | :--- | :--- |
| 数据模型（schema.sql ↔ DBML） | `--model-only` | **硬门禁**，有差异直接失败（见 [`database.md`](../data/database.md) §6.2） |
| 接口（Controller ↔ openapi） | `--report-only` | 只报告不阻断（当前已对齐 0 差异；后续改动接口后需同步更新或重新导出 OpenAPI 快照） |

本文件里的 `paths` 基线由 `scripts/export-openapi.mjs` 从运行中的集群导出，常规更新可重新导出后提交 JSON（无集群环境时也可按现有结构手工同步并用 `check-docs-drift.mjs` 校验）。CI 保持 `--report-only` 以免临时快照滞后卡住合并。
