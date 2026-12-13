# 公开仓库前检查

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：切换仓库可见性前的代码安全、许可证与敏感文件检查清单。

## 当前结论

仓库可以继续作为学习项目整理，但当前不适合直接切换为 Public。原因分为代码安全和代码来源两类，先处理清单中的阻塞项，再修改 GitHub 仓库可见性。

## 代码来源和许可证

仓库说明中引用了黑马天机学堂和 Gitee 上的天机学堂 AI 版项目。项目页面本身只能证明代码来源，不能自动授予复制、改造、再分发或商用权限。当前仓库没有 `LICENSE` 或 `NOTICE` 文件，也没有从引用项目页面核实到可适用的开源许可证。

公开前需要完成以下确认：

1. 确认自己拥有本仓库全部代码、图片、字体、课程资料和示例数据的公开权。
2. 向引用项目作者或版权方确认允许公开改造后的代码，保留要求的署名和版权说明。
3. 根据确认结果加入准确的 `LICENSE` 和 `NOTICE`。没有得到明确授权时，不要自行添加 MIT、Apache-2.0 等许可证。
4. 删除课程平台、商业服务和第三方仓库中不允许再分发的素材。

## 当前仓库需要清理的公开风险

| 位置 | 风险 | 处理要求 |
| --- | --- | --- |
| `tj-auth/src/main/resources/keys/private_key.pem` | 认证私钥已进入 Git | 生成新的本地密钥，移除仓库文件，清理历史记录 |
| `k8s/infra/platform-config.yaml` 中的 `gateway-signing-key` | 生成的 Kubernetes Secret 内嵌私钥 | 改为部署时从 Secret、Vault 或本地忽略文件注入 |
| `k8s/infra/common-config.yaml` | 含有学习环境数据库、RabbitMQ、Nacos 和 Graylog 凭据 | 改为本地示例文件或部署时生成，确认这些凭据没有在其他环境复用 |
| `docker/nacos`、`db` 和初始化配置 | 可能包含演示账号、固定 Token、第三方模板标识 | 逐项确认是演示值还是外部真实值，真实值全部轮换 |
| Git 历史 | 删除当前文件不会删除历史提交中的密钥 | 在备份后使用 `git filter-repo` 或 BFG 清理历史，再强制推送 |

`.gitignore` 只能阻止新的运行期文件进入仓库，不能替代历史清理。只要私钥曾经进入远端历史，就应当按已泄露处理并重新生成。

## 公开前检查命令

在仓库根目录执行：

```powershell
git grep -n -I -E "BEGIN (RSA )?PRIVATE KEY|ghp_|github_pat_|sk-[A-Za-z0-9]|AKIA[0-9A-Z]{16}"
git ls-files | rg -i "(^|/)(\.env|.*private.*key|.*secret.*\.ya?ml|credentials)($|\.)"
git log --all -- tj-auth/src/main/resources/keys/private_key.pem
```

再使用一款密钥扫描工具检查完整 Git 历史。扫描通过后，检查 GitHub Actions 的 Secrets、环境保护规则和日志，确保没有把凭据写入普通变量或构建产物。

## 修改 GitHub 可见性

可见性修改是 GitHub 仓库设置操作，代码提交和推送不会自动把仓库变为 Public。确认来源、许可证、密钥轮换和历史清理完成后，在仓库页面进入 `Settings`、`Danger Zone`、`Change repository visibility`，选择 `Public`，再按页面要求确认仓库名称。

当前工作已完成公开前说明和检查清单，没有替用户修改仓库可见性，也没有未经确认重写远端 Git 历史。这样可以避免在版权或密钥处理尚未完成时把仓库暴露出去。

