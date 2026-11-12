# Kubernetes 下一步

## 当前边界

当前清单是一套完整的本地 Kubernetes 环境。`k8s/infra` 会创建 MySQL、Nacos、Seata、Redis、RabbitMQ 等基础设施，`k8s/apps` 会创建网关、业务服务和前端。

这意味着直接执行 `k8s/deploy.ps1` 时，Kubernetes 会管理自己的 `tj-nacos` 和 `gateway-service`。如果现有环境已经有配置中心和网关，不应直接执行这套完整清单，否则会产生同名服务、配置来源和流量入口冲突。

本地 Docker 测试脚本集中在 `docker/scripts`。Kubernetes 部署不调用这些脚本。Kubernetes 只使用 `k8s/` 下的清单、镜像构建脚本和部署脚本。

## 保留现有配置中心和网关时的接入方式

建议把现有 Nacos 和网关视为集群外部依赖，Kubernetes 只部署业务服务和中间件中确实需要由集群托管的部分。

接入前需要准备以下内容。

- 为业务命名空间提供 `tj-common-config`，其中 `NACOS_SERVER` 指向现有 Nacos 的可访问地址。
- 为业务命名空间提供 `tj-runtime-secret` 和 `tj-security-secret`，避免部署清单覆盖已有凭据。
- 现有 Nacos 发布与权限策略由原配置中心负责，Kubernetes 不再运行 `tj-nacos-config-init` 去覆盖配置。
- 现有网关负责对外路由时，Portal、Admin 的构建地址通过 `-ApiHost` 指向现有网关，小程序 BFF 通过 `-ExternalGatewayUrl` 访问现有网关。Kubernetes 不部署 `gateway-service` 和 API Ingress。
- 外部网关访问业务服务时，需要使用 Kubernetes Service 的可达地址，或者为业务服务提供内部负载均衡入口。

仓库已经提供 `k8s/deploy.ps1 -ControlPlaneMode external`。它要求传入可解析的 `-ExternalNacosHost`，跳过项目自己的 Nacos、Nacos 配置发布任务、网关和 API Ingress。这样保留了完整本地环境的可复现性，也不会猜测外部 Nacos 和网关地址。

## 可以继续加强的部分

### 配置和凭据

把 `tj-runtime-secret` 从仓库内的开发口令改成 External Secrets、Vault 或云密钥服务。把 `platform-config.yaml` 改成构建产物，部署时只发布经过审核的配置版本，并记录 Nacos 配置的版本号。

### 服务可用性

为网关、支付、交易、学习和消息服务增加 PodDisruptionBudget 与至少两个副本。对课程查询、搜索和 AIGC 服务增加 HPA，指标使用 CPU、请求延迟和队列积压。

### 数据安全

为 MySQL、Redis、RabbitMQ、Elasticsearch 和 Seata 增加备份与恢复演练。当前 PVC 只能提供持久化，不能代替备份。

### 网络边界

添加 NetworkPolicy，限制业务服务只访问需要的 MySQL、Redis、RabbitMQ、Nacos、Seata 和 Elasticsearch 端口。外部网关接入后，再把入口流量和内部服务流量分开记录。

### 交付方式

当前镜像使用 `imagePullPolicy: Never`，适合 Docker Desktop 本地集群。正式集群应改为镜像仓库地址、固定镜像摘要和滚动发布策略，并将数据库初始化、Nacos 配置发布和业务部署拆成可重复执行的阶段。

### 观测和恢复

补充 Seata 全局事务、RabbitMQ 重试、支付补偿、Redis 浏览量刷库和 AIGC 调用成本的指标。为关键任务增加失败告警和人工重跑入口。
