# 天机学堂 Kubernetes 方案总结

## 结论

当前项目的 Kubernetes 清单适合本地学习和联调。它可以把业务服务、Redis、RabbitMQ、Seata、Elasticsearch、Canal 等组件部署到 Docker Desktop Kubernetes。

当前采用的部署边界是第三种方式。

- 保留现有 Nacos 配置中心
- 保留现有网关
- Kubernetes 部署业务服务和指定基础设施
- 业务服务通过 `NACOS_SERVER` 连接已有 Nacos
- Portal、Admin 和小程序 BFF 的地址指向现有网关

本项目暂时没有真实生产环境，所以没有继续加入复杂的生产集群资源。

## Docker 和 Kubernetes 能否同时使用

可以同时使用。Docker 负责构建和运行容器，Kubernetes 负责调度容器。

需要避免同时启动两套完整业务环境。Docker Compose 和 Kubernetes 如果都创建自己的 Nacos、网关和业务服务，会产生重复服务注册、配置来源冲突和流量入口冲突。

本地可以选择以下方式。

| 方式 | Docker Compose | Kubernetes | 适用场景 |
| --- | --- | --- | --- |
| 本地全量测试 | 完整启动 | 不启动 | 快速学习和功能调试 |
| K8s 独立测试 | 不启动业务栈 | 启动完整清单 | 独立验证 K8s 清单 |
| 外部控制面混合模式 | 提供现有 Nacos 和网关 | 部署业务服务和指定基础设施 | 当前项目采用 |

## Dockerfile、镜像、容器和 Pod 的关系

一个常见的构建和运行链路如下：

```text
源代码
  ↓ Maven/Node 构建
JAR 或前端 dist
  ↓ Dockerfile
docker build
  ↓
镜像
  ↓ 推送镜像仓库，或导入 Kubernetes 节点
Deployment 使用镜像
  ↓
Pod 创建容器
```

`Dockerfile` 是镜像的制作说明，里面写明基础镜像、文件复制、环境变量和启动命令。当前项目的 Java 服务使用
[`docker/Dockerfile.service`](../docker/Dockerfile.service)，前端使用各自项目目录下的 Dockerfile。

```powershell
# 先生成 Java 构建物，再根据 Dockerfile 构建镜像
mvn -DskipTests package
docker build -f docker/Dockerfile.service `
  --build-arg JAR_FILE=tj-auth/target/tj-auth-0.0.1-SNAPSHOT.jar `
  -t tj/tj-auth:dev .
```

Docker 直接运行镜像时，Docker Engine 会创建容器。Docker Compose 只是把多个镜像、网络、卷和启动顺序写成一个文件，然后调用 Docker Engine 创建多组容器。

Kubernetes 不会把 Docker Compose 文件自动变成 Pod。Kubernetes 读取 `Deployment`、`StatefulSet`、`Service` 等资源清单，根据清单拉取或使用已有镜像，再创建 Pod。Pod 是 Kubernetes 调度的最小单位，Pod 里面可以有一个或多个容器。本项目的后端清单位于 [`k8s/apps/backend-services.yaml`](../k8s/apps/backend-services.yaml)，镜像构建入口位于 [`k8s/build-images.ps1`](../k8s/build-images.ps1)。

在 Docker Desktop 的本地 Kubernetes 中，镜像可以直接由 Docker 构建并被节点使用，所以清单中的 `imagePullPolicy: Never` 适合学习环境。生产集群通常从镜像仓库拉取固定版本或镜像摘要，构建、推送、部署分别由 CI 和 Kubernetes 完成。

这也解释了 Docker 与 Kubernetes 可以同时存在。Docker 负责构建镜像，也可以单独运行容器。Kubernetes 负责根据资源清单调度这些镜像。两套完整业务环境同时启动时，会出现重复注册、端口冲突和数据组件相互连接的问题，因此本项目按部署模式选择一套业务运行边界。

## 当前项目的组件边界

### Nacos

Nacos 同时承担配置中心和服务发现。

业务应用使用 `spring.config.import` 加载 `shared-spring.yaml`、服务配置和公共配置。服务注册和 Gateway 的 `lb://service-name` 路由也使用 Nacos。

Spring Cloud Alibaba 2025.x 要求通过 `spring.config.import` 接入 Nacos，已经不再使用 `bootstrap.yml` 作为配置入口。当前应用配置符合这个方式。[Spring Cloud Alibaba Nacos 文档](https://sca.aliyun.com/docs/2025.x/user-guide/nacos/advanced-guide/)

生产环境应使用独立 Nacos 集群、外部数据库、独立命名空间、认证、备份和监控。当前学习环境使用的 `public` 命名空间和单节点 Nacos 只用于本地验证。[Nacos 部署建议](https://www.nacos.io/en/docs/v3.2/manual/admin/deployment/deployment-best-practices/)

### 网关

现有网关负责 JWT、JWKS、路径鉴权、Sentinel、请求头透传和 Knife4j 聚合。

Kubernetes 只负责业务 Service。现有网关需要通过内部负载均衡、Ingress 或其他网络方式访问这些 Service。Kubernetes 不创建自己的 `gateway-service`。

### gRPC

HTTP 路由通过 Nacos 服务发现。gRPC 使用 Kubernetes Service DNS，例如 `static://auth-service:11011`。

这种组合可以减少 gRPC 对 Nacos 的依赖，但必须持续保持 Nacos 服务名、Kubernetes Service 名和端口一致。

### Seata

Seata Server 仍然通过 Nacos 找到业务客户端使用的事务组。订单和优惠券核销使用同步 Seata AT，支付回调、退款和课表变更使用 RabbitMQ、状态判断、幂等和补偿。

外部控制面模式下，Kubernetes 仍然部署 Seata，但通过 `tj-nacos` 的 ExternalName Service 访问现有 Nacos。

## 外部控制面部署

部署脚本现在支持两种模式。

完整本地模式会创建项目自己的 Nacos、网关和配置发布任务。

```powershell
.\k8s\deploy.ps1 -SkipBuild -SkipImageImport
```

外部控制面模式会跳过以下资源。

- `tj-nacos` Deployment 和 Service
- `tj-nacos-config-init` Job
- `gateway-service` Deployment 和 Service
- API Ingress

使用方式如下。

```powershell
.\k8s\build-images.ps1 `
  -ApiHost https://现有网关域名 `
  -PortalSiteUrl https://现有门户域名

.\k8s\deploy.ps1 `
  -ControlPlaneMode external `
  -ExternalNacosHost nacos.platform.internal `
  -ExternalGatewayUrl http://gateway.platform.internal:10010 `
  -SkipBuild `
  -SkipImageImport
```

`ExternalNacosHost` 只填写可以从 Kubernetes Pod 解析的 DNS 主机名。部署脚本会创建一个命名为 `tj-nacos` 的 ExternalName Service，让已有应用配置继续使用 `tj-nacos:8848`。

`ExternalGatewayUrl` 是 MP BFF 在 Kubernetes Pod 内访问现有网关的地址。Portal、Admin 的浏览器访问地址通过 `-ApiHost` 传给镜像构建脚本，这两个地址可以不同。

外部模式不会向现有 Nacos 发布仓库内的配置。现有 Nacos 需要已经存在业务服务使用的 Data ID、Group、Namespace 和账号权限。

Portal、Admin 和小程序接口地址在前端构建阶段写入，所以外部网关地址必须在构建镜像时通过 `-ApiHost` 提供。

## 当前 K8s 方案与常见 Cloud Alibaba 方案的差异

| 方面 | 当前项目 | 常见生产方案 |
| --- | --- | --- |
| Nacos | 外部控制面模式连接已有 Nacos | 独立 Nacos 集群或云上托管 Nacos |
| 网关 | 保留已有 Spring Cloud Gateway | 由平台统一维护的网关或 API Gateway |
| 配置发布 | 外部模式不运行本项目发布 Job | 配置中心单独审核、发布和回滚 |
| HTTP 服务发现 | Nacos `lb://` | Nacos 或 Kubernetes Service |
| gRPC 服务发现 | Kubernetes Service DNS | 通常统一使用 Kubernetes DNS |
| 镜像 | 本地 Docker Desktop 导入 | 镜像仓库和固定镜像摘要 |
| 密钥 | 学习环境开发 Secret | External Secrets、Vault 或云密钥服务 |
| 数据组件 | 可由 K8s 部署 | 通常使用托管数据库和托管中间件 |

这不是 Cloud Alibaba 和 Kubernetes 的冲突。Spring Cloud Alibaba 负责应用侧的配置和服务发现，Kubernetes 负责容器调度、网络和资源管理。生产环境通常把 Nacos 和网关交给独立平台维护，再让 Kubernetes 只运行应用。

## 学习项目暂时不做的生产化内容

- Nacos 多节点集群和跨可用区部署
- 数据库、Redis、RabbitMQ、Elasticsearch 的高可用集群
- External Secrets 和云密钥系统接入
- HPA、PDB、NetworkPolicy 的完整组合
- 镜像签名、灰度发布和自动回滚
- 全套备份恢复演练

这些内容已经记录在 [Kubernetes 下一步](kubernetes-next-steps.md)，后续需要真正部署时再逐项补齐。
