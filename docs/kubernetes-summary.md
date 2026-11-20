# 镜像与 Kubernetes 工作负载

Dockerfile 描述镜像构建步骤，Compose 集中声明镜像、构建上下文和参数。镜像经本地导入或仓库交给 Kubernetes 节点。

| 资源 | 项目中的用途 |
| --- | --- |
| Deployment | 应用和可重建中间件的滚动发布 |
| StatefulSet | 有状态服务的固定 Pod 名和启动顺序 |
| Service | 稳定的集群内 DNS 和端口 |
| PVC | 持久化数据库、消息队列等状态 |
| ConfigMap / Secret | 注入明文配置和敏感材料 |
| Job | 初始化数据库账户、表、配置中心、搜索索引 |
| NetworkPolicy | 限制跨命名空间流量 |
| Ingress | 通过已有控制器按站点域名路由到 Service |

分阶段发布与可选组件见 [Kubernetes 部署手册](kubernetes-deployment.md)。
