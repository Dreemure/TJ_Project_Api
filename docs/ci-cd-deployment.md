# 自动部署模板

当前仓库已经有完整的 Kubernetes 部署脚本，但 GitHub Actions 里的自动部署模板保持关闭状态。关闭是有意的：项目目前没有生产域名、支付凭证、微信生产配置、容器仓库凭据和 Kubernetes 集群凭据，自动部署无法安全地完成最后一步。

## 当前可以做什么

- CI 会编译、测试、打包、校验 Compose 配置，并构建一个代表性业务镜像。
- 本地 Kubernetes 部署可以使用 `k8s/deploy.ps1`，它会检查集群、构建镜像、导入镜像、发布基础设施、初始化 Nacos/Elasticsearch，再发布业务服务。
- GitHub Actions 中的部署模板位于 `.github/workflows/ci.yaml` 文件末尾，整段都是注释，不会被 GitHub 执行。

## 启用前必须准备

1. 创建 GitHub Environment：`production`。
2. 添加 `KUBE_CONFIG_DATA`，内容是目标集群 kubeconfig 的 Base64 编码。
3. 添加容器仓库地址变量 `CONTAINER_REGISTRY`，以及 `REGISTRY_USERNAME`、`REGISTRY_PASSWORD`。
4. 让所有 Kubernetes Deployment 使用提交号镜像标签，例如 `${GITHUB_SHA}`，不要继续使用 `:dev`。
5. 在集群中准备 RSA、数据库、Redis、TLS、AIGC 等 Secret，并确认缺失 Secret 时服务会拒绝启动。
6. 配置生产 Ingress、HTTPS 证书、合法域名、微信回调白名单和支付回调地址。
7. 先在预发布集群验证数据库初始化、Nacos 配置、健康检查、滚动更新和回滚，再打开生产 Environment 的部署权限。

## 推荐发布顺序

```text
CI 编译与测试
  → 构建并推送不可变镜像
  → 发布基础设施
  → 等待 MySQL / Redis / Nacos / Elasticsearch / RabbitMQ 就绪
  → 发布初始化任务
  → 发布 auth 和 gateway
  → 发布其它 Java 服务、BFF 和前端
  → 等待健康检查
  → 冒烟验证
```

启用模板时，需要补齐注释中标出的“构建并推送镜像”步骤，并在 `kubectl apply` 后按服务逐一等待滚动更新。不要直接把注释里的 `exit 1` 删除后上线；它是为了防止模板在没有镜像发布逻辑时被误认为完整部署流程。
