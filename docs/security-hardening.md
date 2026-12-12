# 安全加固落地说明

本项目按“本地学习环境也能一键启用”的方式落地以下安全能力：

- 每个业务服务独立数据库账号，只授权自己的数据库；
- 网关和公开 Ingress 安全响应头与 CSP；
- 手机号、邮箱、QQ、地区字段 AES-256-GCM 加密；
- 手机号 HMAC 盲索引，支持密文存储下的精确查询；
- Redis 缓存值同样使用 AES-GCM 加密。

## 0. 当前部署边界

集群内网关以 HTTP 访问业务服务，业务 gRPC 使用明文连接。内部 mTLS、证书身份校验与 CRL 检查已于 2026-11 移除，且不恢复：本仓库只做**入口单向 HTTPS**（默认关闭，启用方式见 [入口 TLS](ingress-tls.md)；边界与 TLS/mTLS 概念见该文 §0.1），网关自身不开 TLS，业务进程不持有证书。Kubernetes Service 和 NetworkPolicy 定义网络访问范围；入口启用后由 Ingress 控制器终止外部 HTTPS。 [网络策略](../k8s/infra/network-policy.yaml)

Kubernetes 管理应用、数据库、中间件和初始化 Job。Compose 提供镜像构建清单。首次部署从 API 仓库根目录运行以下命令。

```powershell
./k8s/build-images.ps1
./k8s/generate-security-secrets.ps1
./k8s/deploy.ps1
```

集群准备、镜像导入及可选入口见 [Kubernetes 部署手册](kubernetes-deployment.md)。

## 1. 本地初始化

```powershell
./k8s/generate-security-secrets.ps1
```

首次生成会写入以下本地材料。

- `docker/.env`：随机 MySQL 密码、字段加密密钥和安全开关；
- `docker/keys/`：JWT 签名密钥对（`gateway-jwt-*`、`mp-gateway-jwt-*`）与 `mp-jwt-secret`；
- `k8s/infra/generated-security-secret.yaml`：部署脚本使用的 Secret 清单。

上述文件全部被 `.gitignore` 排除，不能提交。

已有环境应保留 PVC 与本地密钥材料。仅部署中间件和初始化 Job 时使用 `./k8s/deploy.ps1 -InfrastructureOnly`。

## 2. 数据库最小权限

账号命名固定为 `tj_<service>`，例如：

| 服务 | 账号 | 数据库 |
| :--- | :--- | :--- |
| auth-service | `tj_auth` | `tj_auth` |
| user-service | `tj_user` | `tj_user` |
| course-service | `tj_course` | `tj_course` |

普通服务只有目标库的 `SELECT / INSERT / UPDATE / DELETE`。`learning-service`
因为积分榜会按周期创建和删除本库表，额外拥有目标库内的 `CREATE / ALTER / DROP / INDEX / REFERENCES`。

账号由 `docker/mysql/init-service-users.sh` 幂等创建。K8s 通过
`tj-db-service-secrets` 提供独立密码，密码不会进入 Nacos 明文配置。

## 3. 字段加密

`SensitiveFieldCrypto` 使用：

- AES-256-GCM，随机 96 位 IV；
- 独立 HMAC-SHA256 盲索引密钥；
- 密钥必须是 Base64 编码的 32 字节随机值。

当前加密字段：

- `user.cell_phone`
- `user.cell_phone_hash`：HMAC 盲索引，用于精确查询；
- `user_detail.email`
- `user_detail.qq`
- `user_detail.province`
- `user_detail.city`
- `user_detail.district`
- `login_record.cell_phone`

Redis 缓存值同样整体加密。验证码 Redis key 使用手机号盲索引，不再包含手机号明文。

## 4. 安全响应头

网关统一添加：

- `Content-Security-Policy`
- `Strict-Transport-Security`
- `X-Content-Type-Options: nosniff`
- `X-Frame-Options: DENY`
- `Referrer-Policy: no-referrer`
- `Permissions-Policy`
- `Cross-Origin-Opener-Policy`
- `Cross-Origin-Resource-Policy`

公开 Ingress 同步配置 CSP 与安全头，覆盖 Portal、Admin 和 API。

## 5. 生产替换项

本地学习环境把随机密钥放在 `docker/.env`，部署时生成 K8s Secret。
生产环境应由 Vault、KMS 或云 Secrets Manager 注入，并建立：

- 字段密钥与盲索引密钥分别轮换；
- 数据库账号密码定期轮换。

## 6. 当前验证边界

当前已经验证：

- 全量 Maven 测试和打包通过；
- K8s Kustomize 渲染通过；
- 原本地环境已实测独立数据库账号与跨库拒绝；
- 缓存、字段加密和安全响应头有定向测试。

日常开发就是 15 个服务共同启动、经网关把主流程走通，这条链路本身是通的；
没有固化的是"把它写成一条 CI 端到端用例"，以及依赖供应链扫描。
这两项属于工程化补齐，不是功能缺陷。

## 7. Elasticsearch 基础认证（2026-12）

内置 ES 镜像默认开启 xpack 基础认证，只校验账号密码；HTTP/Transport 不启用 TLS（链路加密由入口 TLS 承担）。

- 镜像：`docker/Dockerfile.elasticsearch` 设置 `xpack.security.enabled=true`、`xpack.security.http.ssl.enabled=false`、`xpack.security.transport.ssl.enabled=false`，首次启动读取 `ELASTIC_PASSWORD`。
- Secret：`k8s/generate-security-secrets.ps1` 在 `tj-security-secret` 中写入 `TJ_ELASTICSEARCH_USERNAME=elastic` 与随机 `TJ_ELASTICSEARCH_PASSWORD`，并把密码回写 `docker/.env`，重复执行不会更换。
- K8s：`middleware.yaml` 的 ES 注入上述环境变量；就绪探针改为 TCP（HTTP 探针会被 401 挡住）；canal-adapter 通过 `properties.security.auth: elastic:<密码>` 认证，init 检查接受 200/401。
- 业务服务：`tj-search` 读取 `TJ_ELASTICSEARCH_USERNAME/PASSWORD`（`docker/nacos/search-service.yaml` 已提供占位）；本地直连 ES 时需自行设置这两个变量。
- 验证状态：同一组 xpack 参数已在本地 8.11.4 镜像实测——匿名 `_cluster/health` 返回 401，`elastic:<密码>` 返回 200；8.19.0 镜像构建与 canal 联调的端到端验证，待 Docker 能访问 `docker.elastic.co` 后补做。
