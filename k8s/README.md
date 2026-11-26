# Kubernetes 清单与学习指南

从你写过的一个 Spring Boot 模块开始读。比如 `tj-course` 对应的资源名是 `course-service`，它的 **Deployment 和 Service 都在 `apps/backend-services.yaml`**。用编辑器搜索 `name: course-service`，再看它上面的 `kind`，就能区分这两段。每段资源用 `---` 分隔。只读清单无需启动集群，下面的观察命令需要已部署的环境。[课程服务清单](apps/backend-services.yaml) · [部署手册](../docs/kubernetes-deployment.md)

- [按 Java 模块找清单](#按-java-模块找清单)
- [从零编写的顺序](#从零编写的顺序)
- [目录和文件索引](#目录和文件索引)
- [按顺序学习](#按顺序学习)
- [YAML 字段字典](yaml-field-reference.md)

## 按 Java 模块找清单

表里的资源名同时用于 Deployment 和 Service，也对应 Spring 的 `spring.application.name`。打开清单后搜索第二列的名字即可定位。

| Maven 模块 | K8s 资源名 | K8s 部署清单 | Nacos Data ID |
| --- | --- | --- | --- |
| `tj-gateway` | `gateway-service` | [apps/gateway.yaml](apps/gateway.yaml) | `gateway-service.yaml` |
| `tj-aigc` | `aigc-service` | [apps/aigc.yaml](apps/aigc.yaml) | `aigc-service.yaml` |
| `tj-auth` | `auth-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `auth-service.yaml` |
| `tj-user` | `user-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `user-service.yaml` |
| `tj-course` | `course-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `course-service.yaml` |
| `tj-data` | `data-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `data-service.yaml` |
| `tj-exam` | `exam-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `exam-service.yaml` |
| `tj-learning` | `learning-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `learning-service.yaml` |
| `tj-media` | `media-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `media-service.yaml` |
| `tj-message/message-service` | `message-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `message-service.yaml` |
| `tj-pay/pay-service` | `pay-service` | [apps/backend-services.yaml](apps/backend-services.yaml)，默认 `replicas: 0` | `pay-service.yaml` |
| `tj-trade` | `trade-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `trade-service.yaml` |
| `tj-search` | `search-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `search-service.yaml` |
| `tj-remark` | `remark-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `remark-service.yaml` |
| `tj-promotion` | `promotion-service` | [apps/backend-services.yaml](apps/backend-services.yaml) | `promotion-service.yaml` |

`tj-message` 和 `tj-pay` 是 Maven 聚合模块。各自的 `*-service` 子模块提供运行入口，`*-api`、`*-domain`、`tj-common` 与 `tj-microservice-sdk` 作为依赖使用。[根 pom.xml](../pom.xml)

同一个服务有三处常用配置入口。

| 要找的配置 | 以课程服务为例 |
| --- | --- |
| 镜像、副本、Pod 资源、探针和集群端口 | 在 `apps/backend-services.yaml` 里找 `course-service` 的 Deployment 和 Service |
| Spring 的应用名、Nacos 地址和配置导入 | 模块下的 [application.yaml](../tj-course/src/main/resources/application.yaml)，位置通常是 `src/main/resources/application.yaml` |
| 应用读取的业务配置和共享 Spring 配置 | 源文件在 [docker/nacos/](../docker/nacos/)，搜索同名 Data ID。K8s 版本由 [scripts/generate-nacos-configmap.mjs](../scripts/generate-nacos-configmap.mjs) 生成到 [infra/nacos-config-source.yaml](infra/nacos-config-source.yaml)，**不要手工编辑** |

[generate-backend-services.ps1](generate-backend-services.ps1) 生成合并的 Java 服务清单。长期修改这 13 个服务的镜像、端口或通用 Pod 设置，从脚本里的服务定义和模板改起。[generate-platform-config.ps1](generate-platform-config.ps1) 把 SQL 与中间件配置打包成 ConfigMap；**Nacos 配置不在这里**，它由 `node scripts/generate-nacos-configmap.mjs` 单独生成（网关路由会转换成 K8s Service 地址，因为 Pod IP 不在服务证书的 SAN 里）。两者都由 CI 校验产物与源文件一致。初始化 Job 把 Nacos 配置导入配置中心，Spring 启动后再读取。[Nacos 初始化清单](init/nacos-config-job.yaml)

## 从零编写的顺序

从课程服务出发，先确认它用什么镜像、监听哪个端口、连接哪些依赖。本项目先用 Maven 打出 JAR，再由 Compose 调用通用 Dockerfile 批量构建镜像。课程模块传入自己的 `JAR_FILE`，默认构建出 `tj/tj-course:dev`，随后这个镜像名写进 Deployment 的 `containers[].image`。[通用 Dockerfile](../docker/Dockerfile.service) · [Compose 镜像清单](../docker/docker-compose.yaml) · [构建脚本](build-images.ps1)

镜像只是其中一个输入。接下来按[目录和文件索引](#目录和文件索引)逐步确定命名空间、依赖的 Service 地址、配置名、Pod 标签和对外入口。后面的清单会用前面确定的值填写引用字段。

## 按顺序学习

1. **先弄懂服务怎么跑起来。** 在 `apps/backend-services.yaml` 读课程服务的 `Deployment`。记住 `Deployment → ReplicaSet → Pod → 容器 → Spring Boot`，然后用 `replicas`、`template` 和 `image` 推演一个 Pod 被替换时会发生什么。
2. **再跟一次请求。** 对照 `apps/ingress.yaml`、`apps/gateway.yaml` 和课程的 Service。启用 Ingress 时，控制器按域名和路径把 API 请求交给网关，Spring Cloud Gateway 按 `/course/**` 转到课程服务。本机联调时从网关端口转发进入。最后沿 `Service.selector` 找到 Pod 标签，沿 `targetPort` 找到容器端口。
3. **看配置和健康状态。** 沿课程 Pod 的 `envFrom` 找到 `tj-common-config`、运行配置和安全 Secret，再沿 `NACOS_SERVER` 找到 Nacos Service。对照三个探针，解释应用正在启动、暂时接不了请求和需要重启分别由谁处理。
4. **最后读有状态组件和部署顺序。** 把 `infra/databases.yaml` 的 MySQL StatefulSet 和 `infra/storage.yaml` 的 `tj-mysql-data` 对上，再看 `init/` 的 Job。项目按 `infra → init → apps` 分阶段部署。用 `kubectl kustomize` 查看合并清单，用部署脚本观察阶段间的等待。

从仓库根目录执行下面的命令。第一条只在本地渲染清单，后续命令查询当前上下文的集群。选择自己的学习集群后，从 Deployment、Pod、Service 和 EndpointSlice 对照第二步。

~~~powershell
kubectl kustomize k8s/apps
kubectl config current-context
kubectl -n tj get deploy,rs,pod,svc -l app.kubernetes.io/name=course-service -o wide
kubectl -n tj get endpointslice -l kubernetes.io/service-name=course-service -o yaml
kubectl -n tj describe pod -l app.kubernetes.io/name=course-service
kubectl -n tj logs deployment/course-service --tail=80
~~~

遇到 `Pending`，先看 Pod 的 Events，确认调度、挂载和镜像。看到 `Running` 但 `READY` 为 `0/1`，先看就绪探针、应用日志和 EndpointSlice 的 `conditions.ready`。Pod 已就绪时，从 Service 的标签和端口继续往上查网关与 Ingress 路由。[部署与排障](../docs/kubernetes-deployment.md#5-更新诊断与数据) · [部署后的学习练习](../docs/kubernetes-next-steps.md)

## 跟一次课程请求

启用 Ingress 后，可以沿着课程分类请求经过的资源读清单。

~~~text
api.localhost/course/v2/categorys/getAllOfOneLevel
  → Ingress Controller 将 api.localhost 交给 gateway-service:10010
  → Spring Cloud Gateway 匹配 /course/** 并去掉 /course 前缀
  → 访问 https://course-service:10013
  → Service 选择就绪的课程 Pod，Controller 处理 /v2/categorys/getAllOfOneLevel
~~~

每一跳都能在仓库定位。域名在 Ingress 中，业务路由在 `nacos-config-source` 的 `gateway-service.yaml` 中，课程 Pod 的选择器和端口在课程 Service 中。遇到陌生字段，按这一段资源的 `kind` 查字典。[Ingress](apps/ingress.yaml) · [网关路由](infra/nacos-config-source.yaml) · [课程清单](apps/backend-services.yaml) · [字段字典](yaml-field-reference.md)

## 目录和文件索引

拿课程服务从头推一遍。先问**应用需要什么**，再问**哪个文件声明这个资源、哪个字段引用它**。例如，先定 Nacos 的 Service 名和端口，下一份连接配置才知道该填 `tj-nacos:8848`。

~~~text
应用的镜像、端口和依赖
  → 命名空间、存储、依赖的 Service
  → 配置和 Secret → 初始化 Job
  → 应用的 Pod 模板 → 应用的 Service
  → 网关路由与 Ingress → Kustomize 装配和部署
~~~

这是**确定名称和编写引用的顺序**。有些值可以提前约定。例如，可以先定好课程 Service 将叫 `course-service`、端口为 `10013`，这样生成 Nacos 路由时就有了地址，实际 Service 随 `apps/` 发布。

### 1. 先定应用怎么运行、资源放在哪

| 先读或先写的文件 | 它决定后面怎么写 |
| --- | --- |
| [课程 application.yaml](../tj-course/src/main/resources/application.yaml) · [课程 Nacos 配置](../docker/nacos/course-service.yaml) | Spring 应用名是 `course-service`，它会尝试加载同名 Nacos Data ID，并通过 `NACOS_SERVER` 连接配置中心。课程应用监听 `10013`，后面的 Pod 端口应与它一致 |
| [docker-compose.yaml](../docker/docker-compose.yaml) | 课程镜像默认名 `tj/tj-course:dev`，写入 Pod 模板的 `image` |
| [infra/namespace.yaml](infra/namespace.yaml) | 声明 `tj`，给各层 Kustomization 的 `namespace`、同命名空间的配置引用和 Service 短 DNS 名确定作用范围 |

### 2. 先给依赖定名字和端口

| 先读或先写的文件 | 它决定后面怎么写 |
| --- | --- |
| [infra/storage.yaml](infra/storage.yaml) | 定义 `tj-mysql-data` 等 PVC。数据库和中间件的 Pod 用 `persistentVolumeClaim.claimName` 引用这些名称 |
| [infra/platform-config.yaml](infra/platform-config.yaml) | 生成的 ConfigMap 包含 MySQL 初次初始化 SQL、Nacos 导入文件、Seata / Canal 配置和索引、账户初始化脚本。先识别要挂载的数据和对应的 ConfigMap 名，数据库工作负载与后面的 Job 会按名引用 |
| [infra/databases.yaml](infra/databases.yaml) | MySQL StatefulSet 挂载 `tj-mysql-data` 和初始化 SQL，并引用配套 Headless Service。它提供 `tj-mysql:3306`，供 Nacos、应用和初始化 Job 使用。这里还声明了 `powerjob-mysql` |
| [infra/nacos.yaml](infra/nacos.yaml) | Nacos Service 提供 `tj-nacos:8848` 给 Spring 客户端和导入 Job，另有控制台及 gRPC 端口 |
| [infra/middleware.yaml](infra/middleware.yaml) | 定义 Redis、Elasticsearch、RabbitMQ、PowerJob、Canal、Canal Adapter、Seata 和 Sentinel 的工作负载与地址。例如，课程索引初始化 Job 用 `tj-elasticsearch:9200` |

### 3. 把依赖地址和初始化数据交给消费者

| 接着读或写的文件 | 它引用了前面什么 |
| --- | --- |
| [infra/common-config.yaml](infra/common-config.yaml) | 将前一步的地址写进 `tj-common-config`，例如 `NACOS_SERVER: tj-nacos:8848` 和 MySQL 的主机与端口，同时提供学习环境的运行 Secret。应用在 `envFrom` 引用它们 |
| [generate-security-secrets.ps1](generate-security-secrets.ps1) | 生成 Pod 和 Job 引用的 Secret，例如 `tj-db-service-secrets`、JWT 签名密钥与 mp-api 密钥（TLS 证书 Secret 已于 2026-11 移除）。清单通过 Secret 名和键取得值 |
| [init/nacos-config-job.yaml](init/nacos-config-job.yaml) | 挂载 [infra/nacos-config-source.yaml](infra/nacos-config-source.yaml) 生成的 ConfigMap，把里面的 `course-service.yaml`、`gateway-service.yaml` 等配置发布到 `tj-nacos:8848`。应用启动后按 Data ID 读取 |
| [init/jobs.yaml](init/jobs.yaml) · [init/powerjob-apps-job.yaml](init/powerjob-apps-job.yaml) | 使用已确定的 MySQL、Elasticsearch 和 PowerJob 数据库地址，完成数据库账户、小程序表、搜索索引和 PowerJob 应用的初始化 |

### 4. 写 Pod 模板，再用 Service 接住流量

在课程 Deployment 里写好镜像、配置引用、探针，以及 Pod 的标签 `app.kubernetes.io/name: course-service` 和具名端口 `http: 10013`。这两个值分别决定课程 Service 的 `selector` 和 `targetPort: http`。Service 自己的 `metadata.name: course-service` 与 `port: 10013` 拼成调用方使用的地址。两个资源放在同一个 YAML 文件里。[课程 Deployment 和 Service](apps/backend-services.yaml)

| 文件 | 同样的关系在哪里体现 |
| --- | --- |
| [apps/backend-services.yaml](apps/backend-services.yaml) | 13 个 Java 业务服务的 Deployment 和 ClusterIP Service，按[模块表](#按-java-模块找清单)定位 |
| [apps/aigc.yaml](apps/aigc.yaml) · [apps/gateway.yaml](apps/gateway.yaml) | AIGC 和网关各自的 Deployment 与 Service。网关的 Service 暴露 `gateway-service:10010` |
| [apps/frontends.yaml](apps/frontends.yaml) · [apps/mp-api.yaml](apps/mp-api.yaml) | Portal、Admin 和小程序 BFF 各自的 Deployment 与 Service。BFF 通过自己的 ConfigMap 获得网关地址 `http://gateway-service:10010`。[BFF 配置](infra/mp-api-config.yaml) |

### 5. 有了 Service 地址，再接网关和外部入口

| 要解决的问题 | 文件怎样引用前面的资源 |
| --- | --- |
| 业务请求转给哪个模块 | 网关的 Nacos 配置按 `/course/**` 匹配请求。生成的 K8s 版本把课程规则的 `uri` 写成 `https://course-service:10013`，这里用的是课程 **Service 的名称和端口**。[网关配置源](../docker/nacos/gateway-service.yaml) · [生成后的网关配置](infra/nacos-config-source.yaml) |
| 外部域名进哪个入口 | Ingress 的 `api.localhost` 规则引用 **网关 Service**，所以填 `backend.service.name: gateway-service` 和 `backend.service.port.number: 10010`。其他域名同样引用 Portal、Admin 和 BFF 的 Service。[apps/ingress.yaml](apps/ingress.yaml) |
| 哪些 Pod 允许入口流量 | NetworkPolicy 使用这些入口应用的 **Pod 标签和具名 `http` 端口**。确定了应用标签和端口后就能写策略，部署时策略随 `infra/` 应用。[infra/network-policy.yaml](infra/network-policy.yaml) |

### 6. 最后把资源装配成部署入口

| 文件 | 装配什么 |
| --- | --- |
| [infra/kustomization.yaml](infra/kustomization.yaml) · [init/kustomization.yaml](init/kustomization.yaml) · [apps/kustomization.yaml](apps/kustomization.yaml) | 各自用 `resources` 引用已写好的 YAML，组成基础设施、初始化任务、应用三个部署阶段 |
| [kustomization.yaml](kustomization.yaml) | 汇总上述三个目录，供 `kubectl kustomize k8s` 查看渲染后的资源 |
| [local-apps/kustomization.yaml](local-apps/kustomization.yaml) | 引用 `../apps`，按资源名覆盖用户服务的演示账号配置，并移除可选 Ingress |
| [observability/kustomization.yaml](observability/kustomization.yaml) | 可选观测层入口。先定义 [PVC](observability/storage.yaml) 和 [Graylog Secret](observability/graylog-secret.yaml)，[观测工作负载](observability/workloads.yaml) 再按名引用 |

**实际部署时**，先构建镜像并让集群节点可以获取它，再由脚本应用 `infra/`、提交并等待 `init/` 完成、发布 `apps/`，按需启用 Ingress。阶段间的等待由部署脚本执行。[deploy.ps1](deploy.ps1) · [部署手册](../docs/kubernetes-deployment.md)

### 相关脚本

| 脚本 | 用途 |
| --- | --- |
| [build-images.ps1](build-images.ps1) / [import-images.ps1](import-images.ps1) | 通过 Docker Compose 构建应用镜像，将本地镜像导入支持的学习集群 |
| [generate-backend-services.ps1](generate-backend-services.ps1) / [generate-platform-config.ps1](generate-platform-config.ps1) | 从服务定义和仓库配置源生成 `apps/backend-services.yaml` 和 `infra/platform-config.yaml`（SQL / canal / seata 等） |
| [../scripts/generate-nacos-configmap.mjs](../scripts/generate-nacos-configmap.mjs) | 从 `docker/nacos/` 生成 `infra/nacos-config-source.yaml`（Nacos 种子配置）；CI 用 `--check` 校验漂移 |

部署命令与前置条件见[快速开始](../README.md#快速开始kubernetes)和[部署手册](../docs/kubernetes-deployment.md)。
