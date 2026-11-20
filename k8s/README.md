# Kubernetes 清单

| 路径 | 内容 |
| --- | --- |
| `infra/` | Namespace、配置、网络策略、PVC 和单副本基础设施 |
| `init/` | MySQL 账户与小程序表、Nacos 配置、Elasticsearch 索引和 PowerJob 应用初始化 Job |
| `apps/` | Java、Web、MP BFF 的 Deployment 与 ClusterIP Service |
| `apps/ingress.yaml` | 可选 Ingress，使用集群已有控制器 |
| `local-apps/` | 本机演示覆盖层，启用演示账号，适用于端口转发 |
| `observability/` | 可选的 SkyWalking、Graylog 及其存储 |
| `build-images.ps1` | 通过 Docker Compose 构建镜像 |
| `generate-security-secrets.ps1` | 生成本地 Kubernetes Secret |
| `deploy.ps1` | 准备镜像、分阶段部署并等待资源就绪 |

最短启动命令见 [根 README 的快速开始](../README.md#快速开始kubernetes)。脚本部署、逐条命令部署、访问和排障见 [Kubernetes 部署手册](../docs/kubernetes-deployment.md)。
