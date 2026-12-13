# 密钥管理

仓库**不包含**任何真实私钥。开发环境首次启动前生成：

```powershell
pwsh -File docker/scripts/generate-local-security.ps1
```

脚本在 `docker/keys/` 下生成 `jwt-private.pem` / `jwt-public.pem`（以及网关、小程序密钥），
该目录已被 `.gitignore` 排除。

## 本地开发

- `application-local.yaml` 指向 `file:../docker/keys/jwt-private.pem` 与 `jwt-public.pem`；
  从 `tj-auth/` 目录启动时相对路径生效。
- 网关通过 auth 的 `/jwks` 拉取公钥，不需要私钥。

## 生产部署

- auth 私钥经 Secret/挂载提供（见 `k8s/apps/auth-service.yaml`），`allow-default-key` 必须为 `false`。
- 网关按 `tj.auth.jwks.refresh-interval`（默认 10 分钟）刷新公钥；验签失败触发一次带节流的刷新。

## 轮换

替换密钥文件并重启 auth；网关在刷新间隔内自动更新。泄露的密钥应立即轮换。

> 不要提交任何 `*.pem`、`*.key`、`.env` 到仓库。
