# Kubernetes 全量部署手册

> 目标：把 15 个 Java 后端服务、Portal、Admin 和全部运行时中间件迁移到 Kubernetes。
> 部署完成后不再依赖 Docker Compose 运行，网关 Java 代码和现有 `lb://` 路由保持不变。
>
> 本文以 Docker Desktop Kubernetes 作为本地参考环境；生产集群需要把镜像推送到
> 镜像仓库，并使用正式 Secret、StorageClass、Ingress 和 TLS。

本文描述的是完整本地 Kubernetes 环境。它会创建项目自己的 Nacos 配置中心和
`gateway-service`。如果集群已经有配置中心和网关，请先阅读
[`kubernetes-next-steps.md`](kubernetes-next-steps.md)，确认接入边界后再部署业务服务。

---

## 1. 最终架构

```text
浏览器
  |
  +-- portal.localhost --> tj-portal
  +-- admin.localhost  --> tj-admin
  +-- api.localhost    --> gateway-service
                                |
                                | Nacos Discovery，lb://<application-name>
                                v
                  auth-service / user-service / course-service ...
                                |
                                | gRPC: <application-name>:110xx
                                v
                       Kubernetes Service DNS

同一命名空间 tj 中还包括：
MySQL / PowerJob MySQL / Redis / RabbitMQ / Nacos / Seata
Elasticsearch / Canal / Canal Adapter / PowerJob / Sentinel
SkyWalking OAP/UI / Graylog / Graylog MongoDB / Graylog OpenSearch
```

网关仍负责 JWT 验签、JWKS、白名单、路径级权限、`user-info` 注入、
Sentinel 限流和 Knife4j 聚合。Ingress 只负责集群入口，不替代网关鉴权。

---

## 2. 资源清单

### 2.1 可部署应用

| 工作负载 | Service | HTTP | gRPC |
| :--- | :--- | ---: | ---: |
| `gateway-service` | `gateway-service` | 10010 | - |
| `auth-service` | `auth-service` | 10011 | 11011 |
| `user-service` | `user-service` | 10012 | 11012 |
| `course-service` | `course-service` | 10013 | 11013 |
| `data-service` | `data-service` | 10014 | 11014 |
| `exam-service` | `exam-service` | 10015 | 11015 |
| `learning-service` | `learning-service` | 10016 | 11016 |
| `media-service` | `media-service` | 10017 | 11017 |
| `message-service` | `message-service` | 10018 | 11018 |
| `pay-service` | `pay-service` | 10019 | 11019 |
| `trade-service` | `trade-service` | 10020 | 11020 |
| `search-service` | `search-service` | 10021 | 11021 |
| `remark-service` | `remark-service` | 10022 | 11022 |
| `promotion-service` | `promotion-service` | 10023 | 11023 |
| `tj-portal` | `tj-portal` | 80 | - |
| `tj-admin` | `tj-admin` | 80 | - |
| `tj-mp-api` | `tj-mp-api` | 8080 | - |

Service 名必须与 Nacos `spring.application.name` 一致。这样网关现有
`lb://auth-service` 等配置、gRPC 通道名和 K8s DNS 可以共用一套逻辑名称。

`pay-service` 在仓库默认清单中是 0 副本。它在启动期强校验支付宝商户凭据，
仓库不附带真实凭据；配置凭据后再改为 1 副本，避免无意义的 CrashLoopBackOff。

### 2.2 中间件与观测组件

| 组件 | K8s Service | 持久化 |
| :--- | :--- | :--- |
| 业务 MySQL | `tj-mysql:3306` | `tj-mysql-data` |
| PowerJob MySQL | `powerjob-mysql:3306` | `powerjob-mysql-data` |
| Java 服务 Redis | `tj-redis:6379` | `tj-redis-data` |
| 小程序 BFF Redis | `tj-mp-redis:6379` | `tj-mp-redis-data` |
| Elasticsearch | `tj-elasticsearch:9200` | `tj-elasticsearch-data` |
| RabbitMQ | `tj-rabbitmq:5672/15672` | `tj-rabbitmq-data` |
| Nacos | `tj-nacos:8848/9848/9849` | `tj-nacos-data`、`tj-nacos-logs` |
| Seata | `tj-seata-server:8091/7091` | `tj-seata-data` |
| PowerJob | `tj-powerjob:7700` | `tj-powerjob-data` |
| Canal | `tj-canal:11111` | `tj-canal-data` |
| Canal Adapter | `tj-canal-adapter:8080` | 容器日志 |
| Sentinel | `tj-sentinel:8858` | `tj-sentinel-data` |
| SkyWalking OAP/UI | `tj-skywalking-oap`、`tj-skywalking-ui` | OAP 数据卷 |
| Graylog | `tj-graylog:9000` | `tj-graylog-data` |
| Graylog MongoDB | `tj-graylog-mongodb:27017` | Mongo 数据卷 |
| Graylog OpenSearch | `tj-graylog-opensearch:9200` | OpenSearch 数据卷 |

### 2.3 Compose 中原有但不直接部署的组件

| Compose 服务 | Kubernetes 处理方式 |
| :--- | :--- |
| `tj-node25` | 开发工具容器，不属于运行时依赖，不部署 |
| `tj-nginx-proxy-manager` | 由 Kubernetes Ingress 替代 |

因此“全部迁移”指全部运行时服务和有状态中间件，不包含临时开发工具容器。

---

## 3. 前置条件

### 3.1 Kubernetes

- 必须能执行 `kubectl get nodes`。
- 集群必须有默认动态 StorageClass，PVC 才能自动绑定。
- 本地 Docker Desktop 需要在 Settings -> Kubernetes 中启用集群。
- Elasticsearch/OpenSearch 需要节点 `vm.max_map_count=262144`。Docker Desktop
  可用 `docker exec desktop-control-plane sysctl vm.max_map_count` 检查；
  生产环境应通过节点初始化或 DaemonSet 统一设置，不应依赖特权 initContainer。

### 3.2 Ingress

清单声明了 `ingressClassName: nginx`。本仓库固定并保存了
`k8s/ingress-nginx-v1.13.3.yaml`：

```powershell
docker pull registry.k8s.io/ingress-nginx/controller:v1.13.3
docker pull registry.k8s.io/ingress-nginx/kube-webhook-certgen:v1.6.3
.\k8s\import-images.ps1 -IncludeIngress
kubectl apply -f .\k8s\ingress-nginx-v1.13.3.yaml
kubectl wait -n ingress-nginx --for=condition=available deployment/ingress-nginx-controller --timeout=5m
```

本地清单把 Controller Service 固定为 `ClusterIP`，因为 Windows 上的 80/443
经常已被其他进程占用。入口验收使用 `kubectl port-forward`；浏览器直接访问时
仍建议把 Portal、Admin、网关分别做端口转发。生产环境应把 Service 改为
`LoadBalancer`/`NodePort`，或使用企业已有 Ingress Controller。

### 3.3 本地域名

`*.localhost` 通常会被浏览器解析到 `127.0.0.1`。若本机不解析，可以在
`hosts` 中增加：

```text
127.0.0.1 portal.localhost
127.0.0.1 admin.localhost
127.0.0.1 api.localhost
127.0.0.1 mp-api.localhost
127.0.0.1 nacos.localhost
127.0.0.1 sentinel.localhost
127.0.0.1 powerjob.localhost
127.0.0.1 skywalking.localhost
127.0.0.1 graylog.localhost
```

### 3.4 镜像

本仓库本地清单的 `imagePullPolicy` 统一为 `Never`，必须先把镜像导入节点：

```powershell
.\k8s\import-images.ps1
```

脚本通过 `docker save | ctr images import -` 流式导入，不生成临时 tar 文件。
如果节点容器不是 `desktop-control-plane`，使用
`-NodeContainer <名称>` 指定。生产集群应改用镜像仓库、`IfNotPresent` 和
不可变 digest，不能依赖本地 `Never` 策略。

---

## 4. 构建全部镜像

在仓库根目录执行：

```powershell
.\k8s\build-images.ps1
```

脚本会构建：

1. 15 个业务 Java 应用镜像。
2. `tj/seata-server:2.5.0-mysql`。在官方 Seata 2.5 镜像中加入 MySQL JDBC 驱动，供 `store.mode=db` 使用。
3. `tj/tj-elasticsearch:dev`，包含 IK 分词插件。
4. `tj/tj-mp-api:dev`。
5. `tj/tj-portal:dev`。
6. `tj/tj-admin:dev`。
7. `tj/tj-canal-adapter:dev`。使用 Canal 官方 1.1.7 发布包构建，不再依赖
   无法稳定拉取的 `funnyzak/canal-adapter:1.1.7`。

构建后若 Docker Desktop Kubernetes 没有共享镜像，再执行：

```powershell
.\k8s\import-images.ps1
```

业务 MySQL 直接使用官方 `mysql:8.0`。首次挂载空 PVC 时，MySQL entrypoint
会执行 ConfigMap `database-init-sql` 中的建库和种子 SQL。

前端目录默认是项目根目录下的：

```text
TJ_Project_Admin/
TJ_Project_Protal/
```

如果目录在其他位置，可以显式指定：

```powershell
.\k8s\build-images.ps1 `
  -AdminProject D:\work\TJ_Project_Admin `
  -PortalProject D:\work\TJ_Project_Protal
```

### 4.1 前端接口地址是构建期变量

Portal 和 Admin 的 `VITE_API_HOST` 会内联进静态 JS，运行时修改环境变量无效。
脚本默认以 Ingress 地址构建：

```text
VITE_API_HOST=http://api.localhost
```

如果只使用端口转发，需要重新构建前端：

```powershell
.\k8s\build-images.ps1 `
  -SkipMaven `
  -ApiHost http://localhost:10010 `
  -PortalSiteUrl http://localhost:8081
```

只构建前端之外的资源时可以使用：

```powershell
.\k8s\build-images.ps1 -SkipFrontends
```

### 4.2 小程序前端构建与上传

微信小程序本体不部署为 K8s Pod。构建时把 BFF 地址写入前端产物：

```powershell
cd .\TJ_Project_Mp
$env:VITE_API_HOST = "https://mp-api.example.com"
.\node_modules\.bin\uni.cmd build -p mp-weixin
```

产物位于 `TJ_Project_Mp/dist/build/mp-weixin`，由微信开发者工具上传。正式版要求
`VITE_API_HOST` 使用已备案、配置在微信后台“服务器域名”中的 HTTPS 域名。

本地开发可以使用 `http://127.0.0.1:8080`，并在开发者工具中关闭合法域名校验；
真机不能访问电脑的 `127.0.0.1`。

---

## 5. 分阶段部署

推荐不要直接执行一次性的 `kubectl apply -k k8s`。Nacos 配置和 ES mapping
必须在业务服务启动前写入。仓库提供了自动分阶段脚本：

```powershell
.\k8s\deploy.ps1
```

如果镜像已经构建完成：

```powershell
.\k8s\deploy.ps1 -SkipBuild
```

脚本顺序如下。

### 5.1 部署基础设施

```powershell
kubectl apply -k .\k8s\infra
kubectl -n tj get pods,pvc -w
```

此阶段部署 Namespace、Secret、ConfigMap、PVC 和所有中间件。
MySQL、Nacos、Redis、RabbitMQ、ES、Seata、PowerJob、Canal、Sentinel、
SkyWalking、Graylog 需要全部 Ready。Canal Adapter 会等 ES 的 `course` 索引，
因此它可能停留在初始化阶段，直到 5.2 的 ES 索引 Job 完成，这是正常顺序。

### 5.2 发布 Nacos 配置并初始化 ES

```powershell
kubectl delete -k .\k8s\init --ignore-not-found=true
kubectl apply -k .\k8s\init
kubectl -n tj wait --for=condition=complete job/tj-nacos-config-init --timeout=10m
kubectl -n tj wait --for=condition=complete job/tj-elasticsearch-init --timeout=10m
```

Nacos Job 会等待 Nacos 就绪，发布 `docker/nacos/` 下全部业务配置和 Sentinel
规则，并逐条回读校验。

### 5.3 部署网关、后端和前端

```powershell
kubectl apply -k .\k8s\apps
kubectl -n tj wait --for=condition=available deployment `
  -l app.kubernetes.io/part-of=tj --timeout=10m
```

业务服务启动后会自动注册到 Nacos。网关通过 Nacos 获取业务 Pod IP，
现有 `lb://` 路由无需改动。

`pay-service` 默认期望 `0/0`。配置支付宝凭据后执行：

```powershell
kubectl -n tj create secret generic tj-pay-secret `
  --from-literal=ALIPAY_APP_ID='<app-id>' `
  --from-literal=ALIPAY_MERCHANT_PRIVATE_KEY='<private-key>' `
  --from-literal=ALIPAY_PUBLIC_KEY='<alipay-public-key>'
kubectl -n tj set env deployment/pay-service --from=secret/tj-pay-secret
kubectl -n tj scale deployment/pay-service --replicas=1
```

微信支付、短信和 OSS/VOD 还需要各自的第三方凭据；没有凭据时，相关业务调用
应返回明确的配置错误，而不是伪造成功。

---

## 6. 首次验证

```powershell
kubectl -n tj get pods -o wide
kubectl -n tj get pvc
kubectl -n tj get svc
kubectl -n tj get ingress
kubectl -n ingress-nginx port-forward svc/ingress-nginx-controller 18088:80
```

Ingress 路由可这样验证，不依赖本机 80 端口：

```powershell
Invoke-WebRequest http://127.0.0.1:18088/auth/v2/jwks -Headers @{ Host = 'api.localhost' }
Invoke-WebRequest http://127.0.0.1:18088/ -Headers @{ Host = 'portal.localhost' }
Invoke-WebRequest http://127.0.0.1:18088/ -Headers @{ Host = 'admin.localhost' }
Invoke-WebRequest http://127.0.0.1:18088/health/ready -Headers @{ Host = 'mp-api.localhost' }
```

Nacos 管理入口可单独转发：

```powershell
kubectl -n tj port-forward svc/tj-nacos 18848:8848
```

打开 `http://127.0.0.1:18848/`，默认 `nacos/nacos`，确认共享配置、
网关配置、Sentinel JSON 规则已经发布，服务列表只有 K8s Pod 实例。

打开 Portal、Admin 和 MP BFF 健康检查：

```text
kubectl -n tj port-forward svc/tj-portal 8081:80
kubectl -n tj port-forward svc/tj-admin 8082:80
kubectl -n tj port-forward svc/gateway-service 10010:10010
kubectl -n tj port-forward svc/tj-mp-api 8080:8080

http://127.0.0.1:8081/
http://127.0.0.1:8082/
http://127.0.0.1:10010/auth/v2/jwks
http://127.0.0.1:8080/health/ready
```

如果浏览器走端口转发，前端镜像的 `VITE_API_HOST` 必须是
`http://localhost:10010`；如果走 Ingress，则必须是 `http://api.localhost`。
这个地址在 Vite 构建期内联，改运行参数无效。

业务验收至少覆盖：

- 未登录受保护接口返回 401，登录后返回 200；
- 网关能获取 auth-service 的 JWKS；
- gRPC 调用正常；
- RabbitMQ 每个消费组只有一个预期副本；
- Seata 全局事务可提交和回滚；
- Canal Adapter 能写入 `course` 索引；
- PowerJob 定时任务只触发一次。

---

## 7. 从 Docker Compose 迁移数据

只迁移容器不会迁移数据。首次切换时按以下顺序处理：

1. 停止 Compose 中的业务服务，避免和 K8s Pod 同时注册到 Nacos。
2. 备份 Docker 卷中的 MySQL、Nacos、RabbitMQ、PowerJob、MongoDB 和 OpenSearch。
3. 先用 K8s 空数据卷启动并确认 PVC 正常。
4. 将业务 MySQL dump 导入 `tj-mysql`。
5. 将 PowerJob 数据库导入 `powerjob-mysql`。
6. 如需保留 RabbitMQ 队列和消息，必须迁移 RabbitMQ 数据目录，不能只重建用户。
7. Nacos 配置可重新导入；业务数据仍以 MySQL 为准。

MP API 的 `mp_account` 表由 Job `tj-mp-db-init` 自动创建。BFF 只保存小程序账号、
刷新会话和限流状态；课程、学习、订单、支付等业务数据仍由 Java 领域服务拥有。

业务库示例：

```powershell
docker compose -f docker/docker-compose.yaml stop `
  tj-gateway tj-auth tj-user tj-course tj-data tj-exam tj-learning `
  tj-media tj-message tj-pay tj-trade tj-search tj-remark tj-promotion

docker compose -f docker/docker-compose.yaml exec -T tj-mysql `
  mysqldump -uroot -proot --databases tj_auth tj_user tj_course tj_data `
  tj_exam tj_learning tj_media tj_message tj_pay tj_trade tj_search `
  tj_remark tj_promotion nacos seata > backup.sql
```

导入前先等待 K8s MySQL Ready：

```powershell
kubectl -n tj rollout status statefulset/tj-mysql --timeout=10m
Get-Content .\backup.sql -Raw | kubectl -n tj exec -i statefulset/tj-mysql `
  -- mysql -uroot -proot
```

生产数据迁移应使用正式备份平台、维护窗口和回滚演练，不建议在业务流量中直接执行。

---

## 8. 端口转发备用入口

没有 Ingress Controller 时仍可使用：

```powershell
kubectl -n tj port-forward svc/tj-portal 8081:80
kubectl -n tj port-forward svc/tj-admin 8082:80
kubectl -n tj port-forward svc/gateway-service 10010:10010
kubectl -n tj port-forward svc/tj-nacos 8849:8849
```

使用端口转发时，Portal/Admin 镜像必须按以下地址重新构建：

```text
VITE_API_HOST=http://localhost:10010
```

---

## 9. 配置与密钥

当前 Secret `tj-runtime-secret` 使用开发弱口令：

- MySQL：`root/root`
- RabbitMQ：`admin/admin123`
- Nacos：`nacos/nacos`
- PowerJob：`powerjob/No1Bug2Please3!`
- Graylog：默认管理员密码仍为原 Compose 配置

生产部署至少需要：

- 用 External Secrets、Vault、KMS 或云密钥服务替换 `tj-runtime-secret`；
- 不给后端 Service 创建公网 Ingress；
- 给 Nacos、Sentinel、PowerJob、Graylog 增加认证和访问控制；
- 为核心入口启用 HTTPS；
- 配置 NetworkPolicy，只允许网关调用业务服务；
- 固定镜像 digest，并增加镜像扫描。

Admin 的刷新令牌使用 HttpOnly Cookie。跨域部署时需要使用同站子域名和 HTTPS，
否则浏览器可能拒绝 `Secure` / `SameSite=None` Cookie。生产不要直接使用
纯 HTTP 的不同站点域名。

---

## 10. 滚动更新与停止

后端清单使用 `/actuator/health` 作为 startup/readiness，TCP 作为 liveness，
`preStop` 等待 10 秒，`terminationGracePeriodSeconds` 为 45 秒，Spring
配置中的优雅停机为 30 秒。

Nacos 临时实例注销与 K8s Endpoint 更新存在时间差，发布时应重点检查：

- 滚动期间是否出现 5xx；
- Nacos 是否保留已退出 Pod；
- gRPC 长连接是否需要重新建连；
- RabbitMQ 消费端是否短暂重复消费。

停止应用但保留中间件和数据：

```powershell
kubectl delete -k .\k8s\apps
```

完全删除部署会同时删除 PVC 数据，执行前必须备份：

```powershell
kubectl delete namespace tj
```

---

## 11. 常见故障

| 现象 | 优先检查 |
| :--- | :--- |
| `ImagePullBackOff` / `ErrImageNeverPull` | 是否执行了 `import-images.ps1`；节点容器名称是否正确 |
| PVC 一直 Pending | 是否有默认 StorageClass；存储类是否支持 ReadWriteOnce |
| MySQL Pod 无权限写卷 | `fsGroup: 999` 是否被 StorageClass 支持 |
| Nacos 起不来 | MySQL 是否 Ready；Nacos 数据库是否已初始化 |
| 网关 40100 | auth-service 是否 Ready；Nacos 是否有 auth 实例；JWKS 是否可访问 |
| 网关存在但业务 503 | 业务是否注册到 Nacos；Service/application name 是否一致 |
| gRPC 连接失败 | 对应 Service 的 110xx 端口是否存在且 Pod Ready |
| 页面正常但接口失败 | 前端 `VITE_API_HOST` 是否指向 `http://api.localhost` |
| 登录后刷新失效 | Admin 与 API 是否同站；是否使用 HTTPS 和正确 Cookie 策略 |
| ES/OpenSearch 启动失败 | `vm.max_map_count` 是否设置成功 |
| Canal 不写 ES | ES init Job 是否完成；Canal Adapter 是否在 ES mapping 之后启动 |
| Graylog 反复重启 | Mongo/OpenSearch 是否 Ready；密码 Secret 是否变化 |

查看日志：

```powershell
kubectl -n tj logs deploy/gateway-service --tail=200
kubectl -n tj logs deploy/tj-nacos --tail=200
kubectl -n tj logs deploy/tj-elasticsearch --tail=200
kubectl -n tj get events --sort-by=.lastTimestamp
```

---

## 12. 验收清单

- [ ] 所有 PVC 为 `Bound`。
- [ ] 所有基础设施 Pod Ready。
- [ ] Nacos 配置 Job 成功。
- [ ] ES 索引 Job 成功。
- [ ] 除无凭据的 `pay-service` 外，13 个后端、Portal、Admin、MP API 全部 Ready。
- [ ] 有支付凭据时，`pay-service` 改为 1 副本并 Ready。
- [ ] `tj-mp-api` Ready，且 `/health/ready` 返回 200。
- [ ] Nacos 只显示 K8s Pod 实例。
- [ ] `api.localhost/auth/v2/jwks` 返回 200。
- [ ] Portal 与 Admin 页面正常加载。
- [ ] 登录、刷新、退出正常。
- [ ] 受保护接口未登录返回 401，登录后返回 200。
- [ ] gRPC 调用正常。
- [ ] RabbitMQ 消息正常且消费组不重复。
- [ ] Seata 提交与回滚正常。
- [ ] Canal 同步 ES 正常。
- [ ] PowerJob 定时任务仅触发一次。
- [ ] MP BFF OpenAPI 文件已导入 Apifox。
- [ ] 滚动发布期间没有持续 5xx。
- [ ] 已通过维护窗口备份并验证数据恢复。

---

## 13. 当前清单的边界

这套清单解决的是“把现有 Compose 全量搬进 Kubernetes”，不是一键变成生产高可用集群：

- Nacos 使用 Standalone 单副本。
- MySQL、RabbitMQ、MongoDB 和两套 OpenSearch/Elasticsearch 都是单副本。
- PowerJob、Seata、Sentinel 也是单副本。
- Ingress 默认是 HTTP，不包含证书签发。
- Secret 是仓库内的开发弱口令。
- 微信小程序正式请求域名必须是已备案并配置在微信后台的 HTTPS 域名。

生产环境建议：

- MySQL、Redis、RabbitMQ、Elasticsearch 使用云托管产品或成熟 Operator；
- Nacos 使用集群模式并配置共享数据库；
- Seata TC 使用独立高可用部署；
- Ingress 配置 TLS、WAF 和可信域名；
- 使用 GitOps 固定镜像 digest 和配置版本；
- 为每一个有状态组件制定备份、恢复、升级与故障转移预案。

---

## 14. Docker Desktop 历史验证记录

以下记录来自之前一次 `docker-desktop` Kubernetes 验证，不代表当前工作区已经重新执行。本轮没有可用的 Kubernetes 集群，因此提交前应按本章清单重新检查：

- 所有 PVC 为 `Bound`，三个初始化 Job 均 `Complete`。
- 13 个 Java 业务后端服务 Ready；`pay-service` 因仓库没有支付宝凭据按设计保持
  `0/0`。
- Portal、Admin、MP BFF、Gateway、Canal Adapter、SkyWalking UI 全部 Ready。
- Nacos 服务列表包含 13 个 K8s 业务后端服务实例。
- 网关 `/auth/v2/jwks` 返回 HTTP 200。
- MP BFF `/health/ready` 返回 HTTP 200，且确认依赖 Java 网关。
- Portal、Admin 首页返回 HTTP 200。
- ingress-nginx v1.13.3 可用，`portal.localhost`、`admin.localhost`、
  `api.localhost`、`mp-api.localhost`、`skywalking.localhost` 五条路由
  经端口转发实测返回 HTTP 200。
- Canal Adapter 已连接 `example` destination，并加载 ES7 映射配置。

SkyWalking Horizon UI 的本地管理员为 `admin`，密码为
`TJ-local-Admin-2026!`。它只存在 `tj-observability-auth` Secret 中，生产环境
必须替换为企业 LDAP/OIDC。该 UI 的 `latest` 会升级为要求 OAP 11 的 Horizon
版本，因此当前清单完成了 OAP 9.7 兼容配置；不要直接改用浮动的 `latest`。

## 15. 清理构建物

清理前先确认不再需要把应用镜像导入节点。至少保留 `docs/`、`k8s/`、Dockerfile
和源代码，以下目录与镜像都可以从源码重新生成。

停止应用工作负载后删除本次构建的节点镜像和 Docker 镜像：

```powershell
kubectl -n tj scale deployment `
  gateway-service auth-service user-service course-service data-service `
  exam-service learning-service media-service message-service pay-service `
  trade-service search-service remark-service promotion-service `
  tj-mp-api tj-portal tj-admin tj-canal-adapter tj-elasticsearch `
  tj-skywalking-oap tj-skywalking-ui --replicas=0

$nodeImages = docker exec desktop-control-plane ctr -n k8s.io images ls -q |
  Where-Object { $_ -like 'docker.io/tj/tj-*' }
foreach ($image in $nodeImages) {
  docker exec desktop-control-plane ctr -n k8s.io images rm $image
}

$projectImages = docker images --format '{{.Repository}}:{{.Tag}}' |
  Where-Object { $_ -like 'tj/tj-*' }
foreach ($image in $projectImages) { docker image rm $image }
```

清理 Canal 官方包与解压目录：

```powershell
$adapterRoot = (Resolve-Path .\docker\canal-adapter).Path
if (-not $adapterRoot.StartsWith((Resolve-Path .).Path)) { throw '路径校验失败' }
Remove-Item -Recurse -Force -LiteralPath (Join-Path $adapterRoot 'release')
Remove-Item -Force -LiteralPath (Join-Path $adapterRoot 'canal.adapter-1.1.7.tar.gz')
```

清理 Maven 与 Docker 构建缓存：

```powershell
mvn clean
docker builder prune -f
```

删除节点镜像后，Pod 重启会重新进入 `ErrImageNeverPull`；需要重新执行
`build-images.ps1` 和 `import-images.ps1` 才能恢复。
