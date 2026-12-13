# 后端文档

| 主题 | 文档 |
| --- | --- |
| 架构与配置 | [架构](architecture.md)、[配置](configuration.md)、[数据库](database.md)、[轻量级 CQRS](cqrs.md)、[Seata 业务边界](seata-business-strategy.md) |
| Java 后端 | [Spring 注解速查](spring-annotations.md)、[Lombok 注解约定](lombok-conventions.md) |
| 本地与部署 | [本地开发](local-development.md)、[Kubernetes 总结](kubernetes-summary.md)、[Kubernetes 部署](kubernetes-deployment.md)、[Kubernetes 下一步](kubernetes-next-steps.md)、[日志栈](logging.md)、[发布顺序](rollout.md)、[GitHub Actions 与 Dependabot 字典](github-actions-reference.md)、[CI 存储](github-actions-artifacts.md)、[CI 与 Kubernetes 验证](ci-cd-deployment.md) |
| 学习助手 | [AIGC 接入与配置](aigc-integration.md) |
| 通信与数据 | [gRPC](grpc.md)、[MQ](mq.md)、[事件目录](events.md)、[缓存](cache.md)、[搜索](search.md)、[媒资](media.md) |
| 登录与鉴权 | [认证](authentication.md)、[请求签名](request-signing.md)、[小程序登录](miniapp-login.md) |
| 安全 | [加固与整体评价](security-hardening.md)、[安全基线审计](security-audit.md)、[前端错误上报](client-error.md)、[Spring Security 实现](spring-security-impl.md)、[公网入口 TLS](ingress-tls.md)、[限流](sentinel-rate-limiting.md) |
| 当前状态 | [工作审计](work-audit.md)、[文档规范](documentation-standard.md)、[公开仓库前检查](public-repository.md) |
| 性能 | [JVM](jvm-tuning.md)、[GraalVM](graalvm.md) |

说明集中到对应主题，其他文档用链接引用。注释保留用途、边界和必要原因；长说明放文档。待办须核对代码，并区分未实现、未配置和未验证。

文档规范见 [documentation-standard.md](documentation-standard.md)。当前待办和验证状态只看 [work-audit.md](work-audit.md)，统一区分已实现、未实现、未验证和待配置。
