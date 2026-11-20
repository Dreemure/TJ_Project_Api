# 安全加固落地说明

本项目按“本地学习环境也能一键启用”的方式落地以下安全能力：

- 每个业务服务独立数据库账号，只授权自己的数据库；
- 服务间 gRPC mTLS，并按证书 CN 限制调用方；
- 网关到业务服务 HTTP mTLS；
- 本地 CRL 证书吊销检查；
- 网关和公开 Ingress 安全响应头与 CSP；
- 手机号、邮箱、QQ、地区字段 AES-256-GCM 加密；
- 手机号 HMAC 盲索引，支持密文存储下的精确查询；
- Redis 缓存值同样使用 AES-GCM 加密。

## 0. 当前部署边界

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
- `docker/tls/`：内部 CA、14 张服务证书和 CRL；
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

## 3. mTLS 与身份授权

默认部署通过 Kubernetes Secret 向业务 Pod 注入下列安全开关。

```yaml
TJ_TLS_ENABLED: "true"
TJ_TLS_CLIENT_AUTH: require
TJ_HTTP_CLIENT_AUTH: want
TJ_MTLS_ENABLED: "true"
TJ_MTLS_CRL_ENABLED: "true"
```

gRPC 客户端必须出示证书，服务端按 `tj.mtls.rules` 中的 CN 白名单授权。
HTTP 业务路径由公共过滤器要求 `gateway-service` 证书。Kubernetes 在独立的管理端口检查健康状态。
网关使用业务 Service 的 DNS 名调用下游 HTTPS，公开 HTTPS 可由 Ingress 终止。

## 4. 证书吊销

```powershell
# 吊销单个服务证书并重新发布 CRL
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/manage-internal-crl.ps1 -Revoke remark-service

# 检查 CRL 剩余有效期
powershell -NoProfile -ExecutionPolicy Bypass -File docker/tls/manage-internal-crl.ps1 -Check
```

应用启动时会验证 CRL 签名与有效期；请求处理阶段会拒绝吊销列表中的证书。
CRL 文件缺失、过期或无法验证时采用失败关闭。
生成 CRL 后重新运行 `./k8s/generate-security-secrets.ps1` 并应用更新后的 Secret，滚动重启使用该 CRL 的服务。

K8s 中每个服务只挂载 `tj-tls-<service>` Secret，里面包含：

- 该服务自己的证书和私钥；
- 内部 CA；
- 当前 CRL。

不会把所有服务的私钥挂进同一个 Pod。

## 5. 字段加密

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

## 6. 安全响应头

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

## 7. 生产替换项

本地学习环境把随机密钥放在 `docker/.env`，部署时生成 K8s Secret。
生产环境应由 Vault、KMS 或云 Secrets Manager 注入，并建立：

- 字段密钥与盲索引密钥分别轮换；
- 90 天叶证书自动续签；
- CRL 定期重新签发和分发；
- 吊销操作审计；
- 数据库账号密码定期轮换。

## 8. 当前验证边界

当前已经验证：

- 全量 Maven 测试和打包通过；
- K8s Kustomize 渲染通过；
- 原本地环境已实测独立数据库账号、跨库拒绝、CRL 吊销及恢复；
- 缓存、字段加密、mTLS 过滤器和安全响应头有定向测试。

尚未固化的验收项是 15 个业务服务共同运行的完整 HTTP/gRPC 端到端流量测试。生产化之前
仍应补齐完整拓扑联调、证书自动续期、CA 私钥托管和依赖供应链扫描。
