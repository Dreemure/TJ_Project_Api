# CI 与 Kubernetes 验证

GitHub Actions 的 CI 编译、测试和打包 Java 模块，校验 Compose 构建文件，渲染 Kubernetes 清单，并构建一个代表性服务镜像。

两份 `.github/` 配置的分工、工作流触发条件和字段参见 [GitHub Actions 与 Dependabot 配置字典](github-actions-reference.md)。

手动运行 CI 时勾选 `run_k8s_smoke`，可在临时单节点 kind 集群验证中间件、初始化 Job 和 Elasticsearch 课程索引。完整应用部署与业务验收见 [Kubernetes 部署手册](kubernetes-deployment.md)。

发布到现有集群时，给镜像加可追踪版本并推送仓库，再执行 `k8s/deploy.ps1 -ImageSource Registry`，传入相同仓库与镜像标签。
