# 部署与运行时

本目录收录把本仓库整套服务跑起来所需的文档：Kubernetes 部署、CI 与集群启动检查、Nacos 配置、入口 TLS、JVM/GraalVM 运行时、本机开发环境和公开仓库检查。

| 文档 | 内容 | 状态 | 最后核对 |
| --- | --- | --- | --- |
| [kubernetes.md](kubernetes.md) | 脚本/手动部署整套服务、镜像来源、节点与端口、现状速览、后续步骤、迁移执行清单 | 现行 | 2026-12-13 |
| [ci-cd.md](ci-cd.md) | GitHub Actions 编译/测试/打包与 kind 集群启动检查、构建产物、工作流字段与 Dependabot 配置 | 现行 | 2026-12-13 |
| [configuration.md](configuration.md) | Nacos 配置体系、发布方式、优先级、设备配置漂移检查与排查 | 现行 | 2026-12-13 |
| [ingress-tls.md](ingress-tls.md) | 入口 HTTPS/TLS 的启用步骤、演练与回滚（仓库默认只提供 HTTP） | 现行 | 2026-12-13 |
| [runtime-tuning.md](runtime-tuning.md) | JDK 25 容器内存/GC/OOM、AOT cache、GraalVM JDK 容器与 native-image 边界 | 现行 | 2026-12-13 |
| [local-development.md](local-development.md) | 本机开发环境启动、网关转发、镜像构建与 `kubectl set image` 更新 | 现行 | 2026-12-13 |
| [public-repository.md](public-repository.md) | 公开仓库前的代码安全、许可证与敏感文件检查清单 | 现行 | 2026-12-13 |

2026-12-13 重组：原根目录 `kubernetes-summary.md`、`kubernetes-next-steps.md`、`rollout.md` 已并入 `kubernetes.md`（第 6–8 节），`github-actions-artifacts.md`、`github-actions-reference.md` 已并入 `ci-cd.md`，`graalvm.md` 已并入 `runtime-tuning.md`，原文件删除。

## 维护约定

**状态图例**

| 状态 | 含义 |
| --- | --- |
| 现行 | 与当前代码/集群一致，可直接照做 |
| 部分过时 | 主体仍可用，但部分命令、配置或结论已变化，正文内已标注 |
| 历史记录 | 仅保留当时的过程和结论，不再作为操作依据 |

**更新规则**

- 每篇文档 H1 下保留状态头三行（状态、最后核对、适用）；修改正文时同步“最后核对”日期，状态变化时更新状态。
- 被新方案推翻的段落不直接删除，标注“（历史阶段结论）”并保留可追溯的依据。
- 合并旧文档时去重但保留全部有效内容；命令、YAML 片段、端口、命名保持原样。
- 新增部署类文档先放入本目录，再在表格和链接中登记。

**相关目录**

- [../architecture/](../architecture/)：端口、镜像、调用链与数据层的总体说明
- [../data/](../data/)：数据库、MQ、缓存等数据层细节
- [../guides/](../guides/)：构建、镜像、测试等操作指南
- [../operations/](../operations/)：日常运维、巡检与故障处理
- [../security/](../security/)：证书、请求签名与入口安全细节
- [../services/](../services/)：各服务的接口与实现说明
- 仓库级：[../../k8s/](../../k8s/) 清单、[../../docker/](../../docker/) 编排与脚本、[../../.github/workflows/](../../.github/workflows/) CI 定义
