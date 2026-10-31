# GitHub Actions Artifact 配额与 CI 上传策略

## 1. 错误含义

```text
Failed to CreateArtifact: Artifact storage quota has been hit.
Unable to upload any new artifacts.
```

这不是 `actions/upload-artifact@v4` 路径或权限错误，也不是 Maven 测试失败。
GitHub Actions Artifact 使用账户级共享存储配额；配额满后，该账户下所有仓库
都无法创建新 Artifact。GitHub 的用量通常是延迟统计的，删除后不会立刻刷新。

## 2. 当前 CI 策略

`.github/workflows/ci.yaml` 现在默认不创建 Artifact：

- 单元测试失败时，直接把 `target/surefire-reports/*.txt` 的前 160 行打印到
  Actions 日志，足够定位常见测试失败。
- `jar-manifest.md` 仍会在构建成功时生成并打印，不再单独占用 Artifact。
- Artifact 上传改为可选，只有仓库变量 `UPLOAD_CI_ARTIFACTS=true` 时才执行。
- 可选上传合并为一个 `ci-diagnostics-<run_id>`，保留 2 天，并启用最高压缩。
- 即使配额再次耗尽，上传步骤 `continue-on-error: true`，不会把本来通过的
  构建错误地标红。

因此配额恢复期间不需要反复修改 YAML，CI 也能正常反馈编译和测试结果。

## 3. 立即处理配额

先在 GitHub：`Settings -> Billing and plans -> Plans and usage` 查看
Actions storage 是全账户配额还是其他仓库占用。

使用 GitHub CLI 查看当前仓库未过期 Artifact：

```powershell
gh api --paginate repos/{owner}/{repo}/actions/artifacts `
  --jq '.artifacts[] | select(.expired == false) | [.id, .name, .size_in_bytes, .created_at] | @tsv'
```

删除指定 Artifact：

```powershell
gh api -X DELETE repos/{owner}/{repo}/actions/artifacts/<artifact-id>
```

也可以打开仓库 `Actions -> 对应运行 -> Artifacts` 手动删除。若账户下有多仓库，
每个仓库都要检查；只清理当前仓库不一定能立即恢复配额。

GitHub 会在 6-12 小时内重新计算用量。删除或调整保留期后，不要连续重跑上传步骤，
否则仍会看到旧配额导致的失败。

## 4. 配额充足后恢复上传

默认策略不需要任何操作。确需保留测试报告时，设置仓库变量：

```powershell
gh variable set UPLOAD_CI_ARTIFACTS --body true
```

关闭上传：

```powershell
gh variable set UPLOAD_CI_ARTIFACTS --body false
```

建议仍保持 1-3 天短保留期，不要上传 jar 本体，也不要为每次运行创建多个
Artifact。当前 `ci-diagnostics` 已把测试报告和 jar 清单合并为一个附件。

## 5. 为什么不直接用 `if: always()` 强制上传

配额满时“强制上传”只会让每一步都多一次失败，并且可能掩盖真正的测试失败。
诊断信息优先输出到日志；Artifact 是额外能力，不是 CI 正确性的前提。

相关文档：

- GitHub Billing 官方说明：<https://docs.github.com/billing/managing-billing-for-github-actions/about-billing-for-github-actions#calculating-minute-and-storage-spending>
- GitHub Artifact 保留期：<https://docs.github.com/actions/managing-workflow-runs-and-deployments/managing-workflow-runs/removing-workflow-artifacts>
