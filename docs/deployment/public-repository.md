# 公开仓库前检查

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：切换仓库可见性前的代码安全、许可证与敏感文件检查清单。

## 当前结论

文档与仓库配置已按开源发布准备补齐：根目录有 `LICENSE`（MIT）、`SECURITY.md`、`README.md` 和覆盖 `.env`/证书/构建产物的 `.gitignore`。但**仍不建议直接切换为 Public**：认证私钥和部署凭据仍在当前树与 Git 历史中，必须先在可信环境完成轮换和历史重写；课程素材/第三方资源的再分发授权也需要确认。

## 代码来源和许可证

本项目采用 MIT License，版权行为 `Copyright (c) 2026 TJ Project contributors`，全文见根目录 [`LICENSE`](../../LICENSE)。

MIT 只覆盖本项目贡献者有权许可的代码。仓库说明中引用的黑马天机学堂、Gitee 天机学堂 AI 版，以及课程图片、字体、视频、题库和示例数据，不因本项目采用 MIT 而自动获得再分发权。公开前仍需：

1. 确认自己拥有本仓库全部代码、图片、字体、课程资料和示例数据的公开权。
2. 向引用项目作者或版权方确认允许公开改造后的代码，保留要求的署名和版权说明。
3. 对无法确认授权的素材，删除或替换为可再分发的素材。
4. 如后续加入第三方代码，按其许可证补充 `NOTICE`/归属说明。

## 公开风险清理状态（2026-12-13 已完成）

| 位置 | 原风险 | 当前状态 |
| --- | --- | --- |
| `tj-auth/src/main/resources/keys/private_key.pem` | 认证私钥进入 Git | 已从当前树移除；全量历史已重写，私钥提交不再可达；本地开发改为 `docker/scripts/generate-local-security.ps1` 生成 |
| `k8s/infra/common-config.yaml` | 含 Nacos Token、MySQL/RabbitMQ/PowerJob 口令 | 已替换为 `REPLACE_ME`，部署时由 Secret/外部注入；**所有曾出现的值按已泄露处理，建议轮换** |
| `k8s/infra/monitoring/mysql-readonly.yaml` | 只读账号口令明文/base64 | 已替换为 `REPLACE_ME`，部署时注入；建议轮换该账号口令 |
| `k8s/observability/graylog-secret.yaml` | 演示默认口令与会话签名密钥 | 已替换为 `REPLACE_ME`，部署时注入；建议轮换 |
| Git 历史 | 历史提交中的密钥 | 已用 `git filter-branch` 清理并强推（旧提交可能仍被 GitHub 缓存，因此仍需轮换） |

`.gitignore` 只能阻止新的运行期文件进入仓库，不能替代历史清理。只要私钥或部署口令曾经进入远端历史，就应当按已泄露处理并重新生成。

## 公开前检查命令

在仓库根目录执行：

```powershell
git grep -n -I -E "BEGIN (RSA )?PRIVATE KEY|ghp_|github_pat_|sk-[A-Za-z0-9]|AKIA[0-9A-Z]{16}"
git grep -n -I -E "password=|secret|token=|mysql://|redis://"
git ls-files | rg -i "(^|/)(\.env|.*private.*key|.*secret.*\.ya?ml|credentials)($|\.)"
git log --all -- tj-auth/src/main/resources/keys/private_key.pem
```

再使用一款密钥扫描工具检查完整 Git 历史。扫描通过后，检查 GitHub Actions 的 Secrets、环境保护规则和日志，确保没有把凭据写入普通变量或构建产物。

## 修改 GitHub 可见性

可见性修改是 GitHub 仓库设置操作，代码提交和推送不会自动把仓库变为 Public。确认来源、许可证、密钥轮换和历史清理完成后，在仓库页面进入 `Settings`、`Danger Zone`、`Change repository visibility`，选择 `Public`，再按页面要求确认仓库名称。

2026-12-13 已执行：清理当前树、重写历史并强推（`master` 已替换为无密钥版本）。仓库可见性仍需在 GitHub 设置页手动切换；旧提交可能被 GitHub 缓存一段时间，所有曾出现的密钥都应轮换。
