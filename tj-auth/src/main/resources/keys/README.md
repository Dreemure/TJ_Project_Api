# 本地开发密钥（RS256）

仓库**不再包含**任何真实私钥/公钥。首次本地启动前先生成：

```powershell
pwsh -File docker/scripts/generate-local-security.ps1
```

脚本会在 `docker/keys/` 下生成 `jwt-private.pem` / `jwt-public.pem`（以及网关、小程序用的密钥对），
该目录已被 `.gitignore` 排除，不会进入版本库。

- `application-local.yaml` 指向 `file:../docker/keys/jwt-private.pem` 与 `jwt-public.pem`；
  从 `tj-auth/` 目录启动时相对路径生效。
- 生产环境通过 Secret/挂载把私钥提供给 auth 容器（见 `k8s/apps/auth-service.yaml`），
  网关通过服务发现拉取 auth 的 `/jwks` 公钥，不需要私钥。
- 密钥轮换：替换 auth 的密钥文件并重启，网关按 `tj.auth.jwks.refresh-interval`（默认 10 分钟）
  重新拉取；验签失败时会触发一次带节流的刷新。

> 仅用于本地开发/联调；泄露的密钥应立即轮换，不要提交任何 `*.pem` 到仓库。
