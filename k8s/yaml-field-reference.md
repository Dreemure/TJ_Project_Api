# Kubernetes YAML 字段字典

按 `kind` 找对应章节。字段路径里的 `[]` 表示列表中的一项，例如 `containers[].image` 是每个容器的镜像。表里优先解释本仓库用到的字段，常见扩展也列在相应资源下。模块名和部署文件的对应关系见 [K8s 学习指南](README.md#按-java-模块找清单)。

- [通用结构、标签和选择器](#通用结构标签和选择器)
- [Deployment 和 StatefulSet](#deployment-和-statefulset)
- [Pod 和容器](#pod-和容器)
- [Service 和 Ingress](#service-和-ingress)
- [ConfigMap、Secret 和存储](#configmapsecret-和存储)
- [Job 和 CronJob](#job-和-cronjob)
- [NetworkPolicy](#networkpolicy)
- [Kustomization](#kustomization)
- [用 kubectl 查字段](#用-kubectl-查字段)

## 通用结构、标签和选择器

| 字段 | 作用 |
| --- | --- |
| `apiVersion` | 资源所属的 API 组和版本。Service、ConfigMap、Secret 等核心资源用 `v1`，Deployment 用 `apps/v1`，Job 用 `batch/v1` |
| `kind` | 资源类型，决定这份 YAML 允许哪些字段 |
| `metadata.name` | 资源名。同一命名空间内可以有同名的 Deployment 和 Service，因为它们属于不同类型 |
| `metadata.namespace` | 命名空间。项目用 `tj`，大部分资源的归属由 Kustomize 设置 |
| `metadata.labels` | 可用于筛选的键值标签。例如 `app.kubernetes.io/name: course-service` 用于关联课程 Pod |
| `metadata.annotations` | 附加给控制器或工具读取的参数。例如 Ingress 用注解配置超时和响应缓冲 |
| `spec` | 描述对象的期望状态，例如副本数。ConfigMap、Secret 等资源的主要内容放在 `data` 等顶层字段 |
| `status` | 控制器或 kubelet 报告的实际状态。可用 `kubectl get ... -o yaml` 查看 |
| `---` | YAML 文档分隔符。一个文件可以放多份资源，比如一个 Deployment 紧跟一个 Service |

| 选择器 | 选择什么 |
| --- | --- |
| `Deployment.spec.selector.matchLabels` | 匹配它管理的 Pod，必须和 `spec.template.metadata.labels` 一致（每个选中的键和值都要出现在模板标签里） |
| `Service.spec.selector` | 直接写要匹配的 Pod 标签键值。所有列出的标签条件都须满足 |
| `matchExpressions[]` | 以 `key`、`operator`、`values` 写集合条件，如 `app.kubernetes.io/name` 属于指定名称集合。NetworkPolicy 用它选中四个入口应用 |

## Deployment 和 StatefulSet

课程服务的 Deployment 通过 ReplicaSet 维持 Pod 数量。StatefulSet 还为各副本提供稳定的名称和身份，例如 `tj-mysql-0`。[课程服务清单](apps/backend-services.yaml) · [MySQL 清单](infra/databases.yaml)

| 路径（相对于 `spec`） | 作用 |
| --- | --- |
| `replicas` | 期望的 Pod 数。课程服务默认 `1`，支付服务默认 `0` |
| `selector` | 控制器用来识别自己管理的 Pod，匹配 Pod 模板的标签 |
| `template.metadata.labels` | 将这些标签加到每个新 Pod 上。课程的 Deployment 和 Service 都会匹配该处的课程标签 |
| `template.spec` | Pod 的模板，包括镜像、环境变量、探针、挂载和安全设置 |
| `revisionHistoryLimit` | Deployment 保留多少旧 ReplicaSet 供回滚 |
| `minReadySeconds` | Pod 需要连续就绪多长时间，才算作控制器的一个可用副本 |
| `progressDeadlineSeconds` | Deployment 在指定时间内缺乏发布进展时会在状态里报告超时 |
| `strategy.type` | Deployment 的更新方式。`RollingUpdate` 分批替换，`Recreate` 先终止旧 Pod 再启动新 Pod |
| `strategy.rollingUpdate.maxUnavailable` | 滚动发布期间允许有多少个期望副本不可用，可用数量或百分比 |
| `strategy.rollingUpdate.maxSurge` | 滚动发布期间允许比期望副本数多创建多少 Pod，可用数量或百分比 |
| `serviceName` | StatefulSet 管理其 Pod 网络身份所用的 Service。项目的 MySQL 配套 Service 是 Headless Service |
| `podManagementPolicy` | StatefulSet 创建、扩缩容 Pod 时使用 `OrderedReady` 默认的顺序，或用 `Parallel` 并行操作 |
| `updateStrategy` | StatefulSet 的更新方式，如自动滚动更新或用 `OnDelete` 在旧 Pod 被删除后使用更新的模板 |
| `volumeClaimTemplates[]` | 为每个 StatefulSet 副本生成独立 PVC 的模板。项目的单副本 MySQL 通过 `volumes[].persistentVolumeClaim.claimName` 引用单独声明的 PVC |

[Deployment 字段](https://kubernetes.io/docs/reference/kubernetes-api/apps/deployment-v1/) · [StatefulSet 概念](https://kubernetes.io/docs/concepts/workloads/controllers/statefulset/)

## Pod 和容器

在独立 Pod 中这些字段位于 `spec`，在 Deployment、StatefulSet 和 Job 中位于 `spec.template.spec`。

| 路径（相对于 Pod 的 `spec`） | 作用 |
| --- | --- |
| `containers[].name` / `image` | 容器名和启动镜像。课程服务使用 `tj/tj-course:dev` |
| `containers[].imagePullPolicy` | 拉取策略。`IfNotPresent` 允许复用节点缓存，`Always` 每次启动都会解析镜像引用并复用已缓存的镜像层，`Never` 要求节点已备好镜像 |
| `imagePullSecrets[]` | 拉取私有仓库镜像时使用的 Secret，可在 Pod 或其 ServiceAccount 上配置 |
| `containers[].command` / `args` | 分别覆盖镜像的入口命令和默认参数。Job 常用 `command` 运行初始化脚本 |
| `containers[].workingDir` | 容器启动命令的工作目录 |
| `containers[].ports[].name` / `containerPort` / `protocol` | 声明端口名、端口号和传输协议，供 Service 和探针引用。实际监听由应用进程负责 |
| `initContainers[]` | 在常规容器之前执行的初始化容器。项目用它等待依赖或准备配置文件 |
| `restartPolicy` | 控制 Pod 中容器退出后的重启行为。Deployment 使用 `Always`，Job 可以用 `OnFailure` 或 `Never` |
| `nodeSelector` / `affinity` | 按节点标签限定调度，或设置更灵活的节点与 Pod 亲和、反亲和规则 |
| `tolerations[]` | 允许 Pod 容忍匹配的节点污点。节点选择还取决于调度器的其他约束 |
| `serviceAccountName` / `automountServiceAccountToken` | 选择 Pod 使用的服务账号，以及是否自动挂载 API 凭据 |

### 环境变量和资源

| 路径（相对于一个容器） | 作用 |
| --- | --- |
| `env[].name` / `value` | 指定一个环境变量及其值。YAML 里的数字和布尔值作为环境变量时写成字符串，例如 `"9001"`、`"true"` |
| `env[].valueFrom.configMapKeyRef` / `secretKeyRef` | 通过 `name` 和 `key` 取 ConfigMap 或 Secret 的单个键，例如课程数据库密码 |
| `env[].valueFrom.fieldRef` | 从 Pod 字段取值，例如将 `metadata.name` 注入进程环境 |
| `envFrom[].configMapRef` / `secretRef` | 批量导入整个 ConfigMap 或 Secret 可用的键。Java 服务通过它取得 `tj-common-config` 等公共配置 |
| `optional` | 配置引用找不到对象或指定键时是否允许容器继续启动，具体作用取决于它所在的引用 |
| `resources.requests.cpu` / `memory` | 容器声明的资源请求，调度器用它判断节点是否有空间。`100m` 是 0.1 个 CPU，`640Mi` 是 640 MiB |
| `resources.limits.cpu` / `memory` | 资源上限。CPU 使用会受节流约束，超出内存上限可能触发 OOM 终止 |

[平台公共配置](infra/common-config.yaml) · [容器资源管理](https://kubernetes.io/docs/concepts/configuration/manage-resources-containers/)

### 三类探针和容器退出

课程容器通过管理端口 `9001` 提供 Spring Boot Actuator 探针。三类探针都由节点上的 kubelet 执行。[课程服务清单](apps/backend-services.yaml) · [Kubernetes 探针](https://kubernetes.io/docs/concepts/workloads/pods/probes/)

| 字段 | 作用 |
| --- | --- |
| `startupProbe` | 允许应用有较长的启动时间。通过后才开始执行就绪和存活探针。达到失败阈值时容器会按重启策略处理 |
| `readinessProbe` | 判断当前是否能接流量。失败会让 Pod 变成未就绪，Service 停止向它发送常规流量 |
| `livenessProbe` | 检查是否需要重启容器。达到连续失败阈值时 kubelet 终止该容器，并按重启策略处理 |
| `httpGet.path` / `port` / `scheme` | 访问 HTTP 健康端点的路径、端口和协议。端口可以写数字或容器端口名，例如 `health` |
| `tcpSocket.port` / `exec.command` | 也可以检查 TCP 是否可连接，或在容器内执行命令并检查退出码。MySQL 清单采用这两种方式 |
| `initialDelaySeconds` / `periodSeconds` / `timeoutSeconds` | 开始探测前的延迟、探测间隔、每次探测超时 |
| `failureThreshold` / `successThreshold` | 连续失败或成功多少次才判定状态变化。启动和存活探针的 `successThreshold` 必须为 1 |
| `lifecycle.preStop` | 容器被正常终止时执行的钩子。课程服务使用短暂等待，给连接摘流量留时间 |
| `terminationGracePeriodSeconds` | Pod 正常终止的时间预算，包含 `preStop` 的耗时 |

### 安全上下文

| 字段 | 作用 |
| --- | --- |
| `securityContext.runAsNonRoot` / `runAsUser` / `runAsGroup` | 要求进程以非 root 启动，并可指定进程的 UID、GID |
| `securityContext.fsGroup` | 在 Pod 级指定卷访问组。能否设置卷权限取决于卷类型和驱动 |
| `securityContext.seccompProfile.type` | 系统调用过滤配置。项目的 Java Pod 使用容器运行时默认配置 `RuntimeDefault` |
| `containers[].securityContext.allowPrivilegeEscalation` | 控制容器进程能否获得比父进程更多的权限 |
| `containers[].securityContext.capabilities.drop` | 移除指定的 Linux capabilities。Java 容器用 `ALL` 移除全部 |
| `containers[].securityContext.readOnlyRootFilesystem` | 将容器根文件系统设为只读，应用需要写入的目录可通过独立卷提供 |

## Service 和 Ingress

### Service

| 路径（相对于 `spec`） | 作用 |
| --- | --- |
| `type: ClusterIP` | 给一组 Pod 提供稳定的集群内地址。Java 服务的 Service 使用这种类型 |
| `type: NodePort` / `LoadBalancer` | 分别通过节点端口、通过集群接入的负载均衡实现提供访问入口 |
| `type: ExternalName` / `externalName` | 用集群内 Service DNS 名作为另一 DNS 名称的别名 |
| `clusterIP: None` | 创建 Headless Service，DNS 可返回后端地址。项目用于 MySQL、RabbitMQ 等 StatefulSet |
| `selector` | 按标签找到后端 Pod。后端地址和就绪状态可以到 EndpointSlice 里查看 |
| `ports[].name` / `protocol` | 给这个 Service 端口命名并声明传输协议 |
| `ports[].port` | 调用方使用的 Service 端口。例如 `course-service:10013` 的 `10013` |
| `ports[].targetPort` | 对应 Pod 的后端端口。课程的 `targetPort: http` 指向容器端口 `10013` 的名字 |
| `ports[].nodePort` | 使用 NodePort 时在节点上提供的端口，可由集群分配 |

在 `apps/backend-services.yaml` 里，课程 Service 的 `selector` 对应 Deployment 的 `spec.template.metadata.labels`，`targetPort` 对应 `spec.template.spec.containers[].ports[].name`。课程的 `health: 9001` 供探针直连 Pod，课程 Service 映射业务 HTTPS 和 gRPC 两个端口。[课程 Service](apps/backend-services.yaml) · [Service 概念](https://kubernetes.io/docs/concepts/services-networking/service/)

下面摘取课程 Service 的 HTTPS 入口。通过 `selector` 和 `targetPort` 两处引用能找到对应的 Pod 和端口。

~~~yaml
apiVersion: v1
kind: Service
metadata:
  name: course-service  # 同一命名空间的调用方可把它用作 DNS 名
spec:
  type: ClusterIP
  selector:
    app.kubernetes.io/name: course-service  # 对应课程 Pod 的标签
  ports:
    - name: http
      port: 10013      # 调用方访问 course-service:10013
      targetPort: http # 对应 Pod 中名为 http 的端口
~~~

EndpointSlice 记录 Service 当前的后端。可以按 `kubernetes.io/service-name=course-service` 筛选，在 `endpoints[].addresses` 看后端地址，在 `endpoints[].conditions.ready` 看后端是否就绪。[EndpointSlice 概念](https://kubernetes.io/docs/concepts/services-networking/endpoint-slices/)

### Ingress

| 字段 | 作用 |
| --- | --- |
| `spec.ingressClassName` | 选择使用哪个 IngressClass。集群中要有相应的控制器执行路由 |
| `spec.rules[].host` | 匹配请求域名，例如 `api.localhost` |
| `spec.rules[].http.paths[].path` / `pathType` | 匹配 URL 路径。`Exact` 匹配完整路径，`Prefix` 按路径段匹配，`ImplementationSpecific` 交给对应控制器解释 |
| `spec.rules[].http.paths[].backend.service.name` / `port` | 把匹配的流量交给同命名空间的 Service，按 Service 端口号或端口名称引用 |
| `spec.defaultBackend` | 提供规则均未匹配时的后端，可按需要配置 |
| `spec.tls[].hosts` / `secretName` | 声明 HTTPS 域名和包含证书与私钥的 Secret |
| `metadata.annotations` | 控制器支持的扩展设置。项目给 ingress-nginx 配置请求体、超时和响应缓冲规则 |

项目启用可选 Ingress 时，`api.localhost` 的规则把请求交给 `gateway-service:10010`，Spring Cloud Gateway 再按 `/course/**` 走课程路由。[入口清单](apps/ingress.yaml) · [Ingress 概念](https://kubernetes.io/docs/concepts/services-networking/ingress/)

## ConfigMap、Secret 和存储

| 资源或字段 | 作用 |
| --- | --- |
| `ConfigMap.data` | 保存字符串配置，可用 YAML 的多行文本保存脚本、SQL 或整份配置文件。项目的 Nacos 导入文件打包在 `nacos-config-source` 中 |
| `Secret.type` | 指定 Secret 的用途和预期的键，如 `Opaque`、`kubernetes.io/tls` |
| `Secret.data` / `stringData` | `data` 接收 Base64 编码的值，`stringData` 接收字符串。Base64 是编码，敏感值的访问仍由集群权限控制 |
| `volumes[].name` | Pod 内的卷名，给容器的 `volumeMounts[].name` 引用 |
| `volumes[].emptyDir` | 随 Pod 创建的临时目录。同一个 Pod 内容器重启后目录还在，Pod 被移除时随之清理 |
| `volumes[].configMap.name` / `secret.secretName` | 从 ConfigMap 或 Secret 生成卷内文件。项目用 Secret 卷挂载 Java 服务的 TLS 文件 |
| `volumes[].configMap.items` / `secret.items` / `defaultMode` | 选择要挂载的键和文件路径，并可设定默认文件权限 |
| `volumes[].projected.sources` | 把多个来源合并到同一个卷。项目的 MySQL 将多个初始化 ConfigMap 投射到一个目录 |
| `volumes[].persistentVolumeClaim.claimName` | 引用同一命名空间的 PVC。项目的 MySQL 用 `tj-mysql-data` |
| `containers[].volumeMounts[].mountPath` / `readOnly` / `subPath` | 指定容器中的挂载路径、是否只读，以及只挂载卷内哪一个子路径 |
| `PVC.spec.resources.requests.storage` | 声明所需的存储容量。PVC 绑定的 PV 提供实际存储 |
| `PVC.spec.accessModes` | 声明挂载方式。`ReadWriteOnce` 表示同一时间可由一个节点以读写模式挂载，`ReadWriteMany` 表示可由多个节点读写，具体支持取决于存储驱动 |
| `PVC.spec.storageClassName` | 选择存储类。省略时可使用集群的默认 StorageClass，项目学习环境依赖该默认设置 |
| `PV.spec.persistentVolumeReclaimPolicy` | PVC 释放后的卷回收策略。常见值 `Retain` 保留卷供管理员处理，`Delete` 由支持该策略的存储驱动删除存储 |

[公共配置](infra/common-config.yaml) · [PVC 清单](infra/storage.yaml) · [卷](https://kubernetes.io/docs/concepts/storage/volumes/) · [持久卷](https://kubernetes.io/docs/concepts/storage/persistent-volumes/)

## Job 和 CronJob

项目用 Job 执行一次性初始化，例如导入 Nacos 配置和初始化数据库账户。CronJob 可按时间表创建 Job。[初始化 Job](init/jobs.yaml) · [Nacos 导入清单](init/nacos-config-job.yaml)

| 类型及字段 | 作用 |
| --- | --- |
| Job `spec.template` / `template.spec.restartPolicy` | 任务使用的 Pod 模板。允许 `Never` 或 `OnFailure` |
| Job `spec.completions` / `parallelism` | 需要完成的任务份数，以及同时运行的 Pod 上限 |
| Job `spec.backoffLimit` | 失败重试预算，耗尽后 Job 被判为失败 |
| Job `spec.activeDeadlineSeconds` | Job 总运行时限，超时后终止该 Job 的运行中 Pod |
| Job `spec.ttlSecondsAfterFinished` | 完成或失败后，要等多少秒才可以被控制器自动清理 |
| CronJob `spec.schedule` / `timeZone` | Cron 表达式和时区 |
| CronJob `spec.jobTemplate` | 每次触发时用来创建 Job 的模板 |
| CronJob `spec.concurrencyPolicy` | 发生任务重叠时的策略。`Allow` 允许同时运行，`Forbid` 跳过新任务，`Replace` 替换旧任务 |

[Job 字段](https://kubernetes.io/docs/reference/kubernetes-api/batch/job-v1/) · [CronJob 概念](https://kubernetes.io/docs/concepts/workloads/controllers/cron-jobs/)

## NetworkPolicy

NetworkPolicy 需要网络插件支持。项目的两条策略允许 `tj` 命名空间内 Pod 互访，并允许从其他来源访问四个入口应用的具名 `http` 端口。[项目网络策略](infra/network-policy.yaml)

| 路径（相对于 `spec`） | 作用 |
| --- | --- |
| `podSelector` | 选择策略作用于本命名空间的哪些 Pod。`{}` 选择其中所有 Pod |
| `policyTypes[]` | 指定控制哪些流量方向。`Ingress` 是进入 Pod，`Egress` 是从 Pod 发出 |
| `ingress[].from` / `egress[].to` | 允许的来源或目的地，可用 `podSelector`、`namespaceSelector` 或 `ipBlock` 表达 |
| `ingress[].ports` / `egress[].ports` | 允许的端口和协议。项目入口策略指定 TCP 和名为 `http` 的 Pod 端口 |

NetworkPolicy 中的 `ingress` 表示流量方向，`kind: Ingress` 则是一种 HTTP/HTTPS 路由资源。[NetworkPolicy 概念](https://kubernetes.io/docs/concepts/services-networking/network-policies/)

## Kustomization

`kustomization.yaml` 由 Kustomize 读取，用来组装其他清单。用 `kubectl kustomize <目录>` 可以查看渲染结果。

| 字段 | 作用 |
| --- | --- |
| `resources[]` | 引用资源文件或其他含有 `kustomization.yaml` 的目录。顶层引用 `infra`、`init` 和 `apps` |
| `namespace` | 为渲染结果中的命名空间资源设置命名空间。项目应用清单用 `tj` |
| `patches[].target` / `path` / `patch` | 选择被覆盖的资源，并提供补丁文件路径或内联补丁。`local-apps` 用它开启用户服务的演示账号 |
| `images[]` | 在渲染时覆盖镜像名称、标签或摘要，可用于不同部署环境 |
| `configMapGenerator` / `secretGenerator` | 根据文件、环境格式内容或字面量生成 ConfigMap、Secret |

[项目应用入口](apps/kustomization.yaml) · [本机覆盖层](local-apps/kustomization.yaml) · [Kustomize 字段](https://kubernetes.io/docs/tasks/manage-kubernetes-objects/kustomization/)

## 用 kubectl 查字段

下面的命令查询当前集群公开的 API 字段，适合核对类型、层级和默认行为。先用 `kubectl config current-context` 确认目标集群。

~~~powershell
kubectl explain deployment.spec.template.spec.containers.readinessProbe
kubectl explain service.spec.ports
kubectl explain job.spec
kubectl explain ingress.spec.rules --recursive
~~~

查项目清单时可以在编辑器里先定位 `kind` 和 `metadata.name`。看应用对象实际状态时再用 `kubectl -n tj get <资源类型> <资源名> -o yaml`。按服务名定位文件见 [模块索引](README.md#按-java-模块找清单)。[kubectl explain](https://kubernetes.io/docs/reference/kubectl/generated/kubectl_explain/)
