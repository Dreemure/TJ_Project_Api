# 本地 Docker 测试脚本

这里的脚本只服务于 Docker Compose 本地测试。

Kubernetes 部署使用 `k8s/` 下的清单和部署脚本，不调用本目录脚本。`docker/nacos/`、`docker/elasticsearch/` 和 `docker/mysql/` 下保留的是容器初始化时需要挂载的配置或初始化文件，不能当作 Kubernetes 部署入口。

## 启动本地基础设施

启用安全 Compose 前先生成本地密码、内部证书和 CRL。

```powershell
pwsh -File docker/scripts/generate-local-security.ps1
```

```powershell
pwsh -File docker/scripts/start-local.ps1
```

默认启动 MySQL、Redis、RabbitMQ、Nacos、Seata、Elasticsearch、Canal、PowerJob、Sentinel 以及初始化任务。业务服务镜像已经构建好时，可以加 `-All` 启动 Compose 中定义的全部服务。

```powershell
pwsh -File docker/scripts/start-local.ps1 -All
pwsh -File docker/scripts/start-local.ps1 -Build
```

安全配置和双向 TLS 使用 Compose 覆盖文件。

```powershell
pwsh -File docker/scripts/start-local.ps1 -Secure
pwsh -File docker/scripts/start-local.ps1 -Secure -MtlsVerify
```

## 检查本地环境

```powershell
pwsh -File docker/scripts/validate-local.ps1
```

## 停止本地环境

```powershell
pwsh -File docker/scripts/stop-local.ps1
pwsh -File docker/scripts/stop-local.ps1 -Volumes
```

`-Volumes` 会删除 Compose 数据卷，只适合没有需要保留的数据的本地测试环境。
