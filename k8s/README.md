# Kubernetes 全量部署资源

本目录把项目运行所需的 Java 服务、Portal、Admin 和中间件全部部署到 Kubernetes。
部署完成后不依赖 Docker Compose 运行；Docker 只用于构建镜像，以及由 Docker Desktop
提供本机 Kubernetes 集群。

完整步骤、数据迁移、注意事项和验收清单见
[`../docs/kubernetes-deployment.md`](../docs/kubernetes-deployment.md)。

当前清单默认创建自己的 Nacos 和 `gateway-service`。已有配置中心和网关的环境请先阅读
[`../docs/kubernetes-summary.md`](../docs/kubernetes-summary.md)，使用 `-ControlPlaneMode external` 部署业务服务。

## 目录

| 路径 | 内容 |
| :--- | :--- |
| `infra/` | Namespace、Secret、PVC、MySQL、Redis、Nacos、RabbitMQ、Seata、PowerJob、ES、Canal、Sentinel、SkyWalking、Graylog |
| `init/` | Nacos 配置发布与 ES 索引初始化 Job |
| `apps/` | 网关、14 个业务服务、MP BFF、Portal、Admin 和 Ingress |
| `build-images.ps1` | 构建全部应用、前端和自定义中间件镜像 |
| `deploy.ps1` | 按基础设施、初始化任务、应用三阶段部署 |
| `generate-platform-config.ps1` | 从 `docker/` 生成 Nacos、Seata、Canal 和 ES 初始化 ConfigMap |
| `generate-backend-services.ps1` | 重新生成后端 Deployment/Service 清单 |

## 最短部署路径

先启用 Docker Desktop Kubernetes，安装 `ingress-nginx`，然后在仓库根目录执行：

```powershell
.\k8s\build-images.ps1
docker pull registry.k8s.io/ingress-nginx/controller:v1.13.3
docker pull registry.k8s.io/ingress-nginx/kube-webhook-certgen:v1.6.3
.\k8s\import-images.ps1 -IncludeIngress
kubectl apply -f .\k8s\ingress-nginx-v1.13.3.yaml
.\k8s\deploy.ps1 -SkipBuild -SkipImageImport
```

本地 Ingress Controller 使用 `ClusterIP`，因为 Windows 的 80/443 可能已被占用。
路由验证先执行 `kubectl -n ingress-nginx port-forward svc/ingress-nginx-controller 18088:80`，
再通过 `Host` 头访问。生产环境应改成 `LoadBalancer`/`NodePort`：

```text
http://127.0.0.1:18088/  Host: portal.localhost
http://127.0.0.1:18088/  Host: admin.localhost
http://127.0.0.1:18088/  Host: api.localhost
http://127.0.0.1:18088/  Host: mp-api.localhost
```

管理和观测入口：

```text
http://nacos.localhost/
http://sentinel.localhost/
http://powerjob.localhost/
http://skywalking.localhost/
http://graylog.localhost/
```

如果没有 `ingress-nginx`，仍可部署，但需要使用 `kubectl port-forward`
逐个访问 Service。当前开发密码都是 Compose 中的弱口令，生产部署前必须替换。

`pay-service` 默认是 0 副本，因为仓库不包含支付宝商户凭据。配置凭据后改成
1 副本；其余 14 个 Java 服务（包含网关）会正常注册或提供入口。

小程序本体由微信开发者工具打包并上传，不需要常驻 Pod；`tj-mp-api` 是它调用的
BFF。Apifox 文档位于 `TJ_Project_Mp_Api/openapi/mp-api.openapi.json`。

本次 Docker Desktop 实测、支付启用步骤和构建物清理命令见
[`../docs/kubernetes-deployment.md`](../docs/kubernetes-deployment.md) 的
第 14、15 节。
