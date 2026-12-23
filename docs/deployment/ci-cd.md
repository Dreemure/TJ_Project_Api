# CI 与 Kubernetes 验证

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：GitHub Actions 的编译、测试、打包与 kind 集群启动检查，以及构建产物、工作流字段和 Dependabot 配置的查阅。

GitHub Actions 的 CI 编译、测试和打包 Java 模块，校验 Compose 构建文件，渲染 Kubernetes 清单，并构建一个代表性服务镜像。本文先给验证流程，再记录构建产物的配额策略和两份 `.github/` 配置的字段字典。

- [CI 与集群启动检查](#ci-与集群启动检查)
- [构建产物](#构建产物)
- [工作流参考](#工作流参考)

## CI 与集群启动检查

手动运行 CI 时勾选 `run_k8s_smoke`，可在临时单节点 kind 集群验证中间件、初始化 Job 和 Elasticsearch 课程索引。完整应用部署与业务验收见 [Kubernetes 部署手册](kubernetes.md)。

发布到现有集群时，给镜像加可追踪版本并推送仓库，再执行 `k8s/deploy.ps1 -ImageSource Registry`，传入相同仓库与镜像标签。镜像仓库的完整命令见 [使用容器仓库](kubernetes.md#使用容器仓库)。

## 构建产物

### 错误含义

```text
Failed to CreateArtifact: Artifact storage quota has been hit.
Unable to upload any new artifacts.
```

这不是 `actions/upload-artifact@v4` 路径或权限错误，也不是 Maven 测试失败。
GitHub Actions Artifact 使用账户级共享存储配额；配额满后，该账户下所有仓库
都无法创建新 Artifact。GitHub 的用量通常是延迟统计的，删除后不会立刻刷新。

### 当前 CI 策略

`.github/workflows/ci.yaml` 现在默认不创建 Artifact：

- 单元测试失败时，直接把 `target/surefire-reports/*.txt` 的前 160 行打印到
  Actions 日志，足够定位常见测试失败。
- `jar-manifest.md` 仍会在构建成功时生成并打印，不再单独占用 Artifact。
- Artifact 上传改为可选，只有仓库变量 `UPLOAD_CI_ARTIFACTS=true` 时才执行。
- 可选上传合并为一个 `ci-diagnostics-<run_id>`，保留 2 天，并启用最高压缩。
- 即使配额再次耗尽，上传步骤 `continue-on-error: true`，不会把本来通过的
  构建错误地标红。

因此配额恢复期间不需要反复修改 YAML，CI 也能正常反馈编译和测试结果。

### 立即处理配额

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

### 配额充足后恢复上传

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

### 为什么不直接用 `if: always()` 强制上传

配额满时“强制上传”只会让每一步都多一次失败，并且可能掩盖真正的测试失败。
诊断信息优先输出到日志；Artifact 是额外能力，不是 CI 正确性的前提。

相关文档：

- GitHub Billing 官方说明：<https://docs.github.com/billing/managing-billing-for-github-actions/about-billing-for-github-actions#calculating-minute-and-storage-spending>
- GitHub Artifact 保留期：<https://docs.github.com/actions/managing-workflow-runs-and-deployments/managing-workflow-runs/removing-workflow-artifacts>

## 工作流参考

本仓库的 `.github/` 有两份 YAML。先看文件由谁读取，再按下面的表查字段。

### 两个文件的分工

GitHub Actions 从 `.github/workflows/` 读取工作流，Dependabot 的配置入口是 `.github/dependabot.yml`。后缀 `.yaml` 和 `.yml` 都表示 YAML，真正决定用途的是文件路径及其字段结构。

| 文件 | 谁读取 | 什么时候生效 | 最终产出 |
| --- | --- | --- | --- |
| [`.github/workflows/ci.yaml`](../../.github/workflows/ci.yaml) | GitHub Actions | 符合条件的 push、PR 或手动运行时 | Maven 编译和测试结果、Compose 与 K8s 清单校验结果、构建日志。按条件还会跑依赖审查和 kind 集群启动检查 |
| [`.github/dependabot.yml`](../../.github/dependabot.yml) | GitHub Dependabot | 按配置的周期检查普通版本更新。安全更新还取决于仓库的安全设置和依赖告警 | 提交建议升级的 PR，供团队查看、验证和合并 |

两份文件会在依赖更新 PR 上接起来。比如 Dependabot 发现 `actions/checkout@v4` 有可升级版本，就可以提出修改 `ci.yaml` 的 PR。这个 PR 的目标分支是配置里的 `master`，符合 CI 的 `pull_request.branches` 筛选条件，随后由 GitHub Actions 运行检查。如果希望检查失败时阻止合并，可以在分支保护规则或规则集中将对应检查设为必需。[工作流事件](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows) · [Dependabot 版本更新](https://docs.github.com/en/code-security/how-tos/secure-your-supply-chain/secure-your-dependencies/configure-version-updates) · [必需状态检查](https://docs.github.com/en/repositories/configuring-branches-and-merges-in-your-repository/managing-protected-branches/about-protected-branches)

~~~text
提交代码或 Dependabot 提出更新 PR
  → GitHub 按 on 判断是否触发 CI
  → CI 按 jobs.<job_id>.if 判断哪些 Job 要运行
  → Runner 按顺序执行每个 Job 的 steps
  → 在 Actions 页查看结果，在 PR 页查看检查状态
~~~

### 怎么读本项目的 CI

先看 `on`。推送 `main`、`master` 或 `develop` 分支会触发，推送匹配 `v*` 的标签也会触发。PR 则看**目标分支**是否在这三个分支里。网页上的 **Run workflow** 来自 `workflow_dispatch`，工作流文件需要存在于默认分支。[事件参考](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows)

再看 `jobs`。一个 Job 会分配自己的 Runner。下面三个 Job 在 YAML 里依次出现，彼此可以独立运行。要声明先后关系时，可以使用 `needs`。[作业依赖语法](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax#jobsjob_idneeds)

| Job ID | 何时运行 | 做什么 |
| --- | --- | --- |
| `build` | 工作流每次触发时运行 | 检出代码，安装 JDK 25，编译、单测、打包。随后校验 Compose 配置、用 `kubectl kustomize` 渲染清单、实际构建 `tj-auth` 镜像。带 `integration` 标签的测试由根 Maven 配置默认排除 |
| `dependency-review` | PR 事件，并且仓库公开或私有仓库显式设置 `ENABLE_DEPENDENCY_REVIEW=true` | 比较 PR 引入的依赖变化，遇到 `high` 或更高严重级别的已知漏洞时让这个检查失败。其执行取决于仓库是否具备 GitHub 依赖审查能力 |
| `k8s-smoke` | 手动运行且勾选 `run_k8s_smoke`，该选项默认关闭 | 创建临时 kind 集群，构建中间件镜像，执行 `-InfrastructureOnly` 部署基础设施和初始化 Job。应用、观测与 Ingress 清单走 server-side dry run，最后查询 Elasticsearch 的课程索引映射 |

想观察一次实际运行，可以打开仓库的 **Actions → CI**，点进某次运行，再按 **Job → Step** 看日志。手动验证 kind 时，在 **Run workflow** 勾选 `run_k8s_smoke`。日常的 `build` 会生成并打印 JAR 清单，开启 `UPLOAD_CI_ARTIFACTS` 后可另外保存诊断附件。生产发布步骤见[使用容器仓库](kubernetes.md#使用容器仓库)。[CI 清单](../../.github/workflows/ci.yaml) · [Maven 配置](../../pom.xml) · [Artifact 策略](#构建产物) · [依赖审查](https://docs.github.com/en/code-security/concepts/supply-chain-security/dependency-review)

### GitHub Actions 字段

#### 工作流顶层

| 字段 | 作用与本项目例子 |
| --- | --- |
| `name` | 工作流的显示名称，这里是 `CI` |
| `on.push.branches` / `tags` | 选择哪些分支或标签的推送触发。分支和标签分别匹配各自的筛选列表 |
| `on.pull_request.branches` | 匹配 PR 的目标分支。检查一个合并到 `master` 的 PR 时，看的是 `master` |
| `on.*.paths` / `paths-ignore` | 可按变动文件路径筛选触发事件。例如只对涉及指定目录的 PR 执行某个工作流 |
| `on.workflow_dispatch.inputs` | 定义手动运行表单的输入项。`description` 是说明，`type` 是类型，`default` 是默认值，`required` 可要求填写 |
| `concurrency.group` | 把需要互斥的运行放在同一组。这里按工作流和 Git ref 分组 |
| `concurrency.cancel-in-progress` | 新运行触发时取消同组正在执行的旧运行。连续提交到同一分支时，可优先验证最新提交 |
| `permissions` | 为内置的 `GITHUB_TOKEN` 声明权限。CI 顶层给 Job 设置 `contents: read`，依赖审查作业单独声明 `contents: read` 和 PR 评论所需的 `pull-requests: write` |
| `env` | 声明环境变量。可放在 workflow、Job 或 Step 上，内层同名值会覆盖外层。本项目用顶层 `JAVA_VERSION` 和 `MAVEN_ARGS` |
| `jobs` | Job 定义的集合。下面的键是 Job ID，例如 `build` 和 `k8s-smoke` |

[GitHub Actions 工作流语法](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax) · [并发控制](https://docs.github.com/en/actions/concepts/workflows-and-actions/concurrency)

#### Job 和 Step

| 字段 | 作用与本项目例子 |
| --- | --- |
| `jobs.<id>.name` | Job 在网页中的显示名，例如 `Build & Test` |
| `runs-on` | 选择 Runner 类型。当前三个 Job 都用 GitHub 托管的 `ubuntu-latest` |
| `timeout-minutes` | 构建、依赖审查和 K8s 集群启动检查的运行时间上限分别是 40、10 和 45 分钟 |
| `needs` | 声明前置 Job，默认等它们成功后才运行。还可以通过 `needs` 上下文取前置 Job 的输出或结果 |
| `strategy.matrix` | 将 Job 展开成多组参数，例如用多个 Java 版本跑同一套测试，步骤里通过 `matrix` 读取当前值 |
| `if` | 控制 Job 或 Step 是否运行。项目用 PR 条件控制依赖审查，用手动输入控制 kind 作业 |
| `steps[]` | 作业内按顺序执行的步骤。前一步写到工作区的文件，后一步可以继续读取 |
| `steps[].name` / `id` | `name` 是给人看的步骤名称，`id` 是后续表达式引用步骤输出的标识 |
| `uses` | 调用可复用的 Action。例如 `actions/checkout@v4` 检出代码，`actions/setup-java@v4` 配置 JDK。后面的 `@v4` 是被调用 Action 的 Git ref |
| `with` | 将输入参数传给 Action。例如 `setup-java` 的 `distribution: temurin`、`java-version`、`cache: maven` |
| `run` | 在 Runner 上执行命令。例如 `mvn $MAVEN_ARGS test`。写 `run: \|` 时，缩进的多行文本作为脚本 |
| `shell` / `working-directory` | 指定脚本解释器和运行目录。kind 作业用 `shell: pwsh` 在 Ubuntu Runner 上执行 Secret 生成和部署脚本 |
| `continue-on-error` | 允许该步骤失败时继续。诊断附件上传用了这个设置，Job 的主要结果仍由编译、测试和校验步骤决定 |
| `environment` | 可将 Job 关联到部署环境，例如 `production`，由环境配置提供审批约束和环境级变量或密钥 |

[Job 与 Step 语法](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax) · [矩阵作业](https://docs.github.com/en/actions/how-tos/write-workflows/choose-what-workflows-do/run-job-variations)

#### 表达式、变量与条件

| 写法 | 作用与本项目例子 |
| --- | --- |
| `${{ ... }}` | GitHub Actions 表达式。例如 `${{ github.run_id }}` 给诊断附件加上运行 ID |
| `github.*` | 本次运行的上下文，例如 `github.event_name` 是事件类型，`github.ref` 是 Git ref |
| `env.*` / `$MAVEN_ARGS` | `env.JAVA_VERSION` 是读取环境变量的 Actions 表达式，`$MAVEN_ARGS` 是 Runner 上的 shell 读取环境变量 |
| `inputs.*` | 读取手动运行或可复用工作流的输入。这里 `inputs.run_k8s_smoke` 是布尔值 |
| `vars.*` | 读取 GitHub 配置变量，例如仓库里的 `UPLOAD_CI_ARTIFACTS`。变量值是字符串，所以此处与 `'true'` 比较 |
| `secrets.*` | 引用 GitHub 保存的密钥，例如发布 Job 需要的仓库密码。密钥的可用范围取决于事件和存放位置 |
| `failure()` | 允许在失败场景执行诊断步骤。本项目用它打印测试报告或 kind 初始化日志 |
| `always()` | 可在前面步骤失败等情况下继续评估当前条件。诊断上传还要求 `vars.UPLOAD_CI_ARTIFACTS == 'true'` |

每个字段允许读取的上下文有自己的范围。Step 名称可用 `${{ env.JAVA_VERSION }}`，Job 的 `name` 可使用 `github`、`needs`、`strategy`、`matrix`、`vars` 和 `inputs`。Dependabot 发起的 PR 也受 GitHub 的事件权限规则约束，其 `GITHUB_TOKEN` 默认只读。依赖审查中的 PR 评论功能要看该次运行拿到的实际权限。[上下文参考](https://docs.github.com/en/actions/reference/workflows-and-actions/contexts) · [表达式与状态函数](https://docs.github.com/en/actions/reference/workflows-and-actions/expressions) · [Dependabot 触发的 Actions 权限](https://docs.github.com/en/code-security/reference/supply-chain-security/dependabot-on-actions)

#### 缓存和 Artifact

| 当前配置 | 用途 |
| --- | --- |
| `actions/setup-java` 的 `cache: maven` | 复用 Maven 下载的依赖，加快后续运行 |
| `actions/upload-artifact` 的 `with.name` / `path` | 指定附件名称和收集哪些文件。当前默认不上传，只有 `UPLOAD_CI_ARTIFACTS=true` 时收集 Surefire 测试报告与 `jar-manifest.md` |
| `if-no-files-found` / `retention-days` / `compression-level` | 决定文件缺失时如何处理、附件保留时间和压缩级别。当前是 `ignore`、2 天和 9 |

缓存用于后续构建复用，Artifact 用于保存本次运行生成的文件。项目的 JAR 文件名、大小和摘要会记录在清单里，诊断附件的开关和存储策略见 [构建产物](#构建产物)。[GitHub 依赖缓存](https://docs.github.com/en/actions/concepts/workflows-and-actions/dependency-caching)

### Dependabot 字段

本仓库为三个生态配置普通版本更新。它们的目标分支都显式写为 `master`，计划在上海时区每周一 09:00 检查。安全更新由仓库安全设置和依赖告警触发，GitHub 对其使用仓库默认分支。[版本更新配置](https://docs.github.com/en/code-security/how-tos/secure-your-supply-chain/secure-your-dependencies/configure-version-updates) · [安全更新配置](https://docs.github.com/en/code-security/how-tos/secure-your-supply-chain/secure-your-dependencies/configure-security-updates)

| `package-ecosystem` | 检查入口 | 分组和开放 PR 上限 |
| --- | --- | --- |
| `maven` | `directory: /`，以根 `pom.xml` 为入口 | 次版本和补丁更新合并，最多 5 个打开的版本更新 PR。Spring Boot、Spring Cloud、Spring Cloud Alibaba、gRPC 和 Protobuf 在忽略列表中 |
| `github-actions` | `directory: /`，查找仓库的工作流依赖，例如 `uses: actions/checkout@v4` | `actions` 组匹配所有 Action 依赖，最多 5 个打开的版本更新 PR |
| `docker` | `directory: /docker`，配置用于检查这里 Dockerfile 的基础镜像依赖 | 次版本和补丁更新合并，最多 3 个打开的版本更新 PR |

| 字段 | 作用 |
| --- | --- |
| `version: 2` | Dependabot 配置文件格式版本 |
| `updates[]` | 每条普通版本更新规则，包括生态、路径、检查时间和 PR 策略 |
| `package-ecosystem` | 选择依赖管理方式，决定去读哪类文件。GitHub 还为 Compose 文件提供 `docker-compose` 生态 |
| `directory` / `directories` | 依赖文件相对仓库根目录的位置，可指定单个目录或多个目录 |
| `schedule.interval` / `day` / `time` / `timezone` | 定义普通版本更新频率和时间，例如 `weekly`、`monday`、`'09:00'`、`Asia/Shanghai` |
| `target-branch` | 普通版本更新检查和开 PR 的目标分支。修改分支配置时，一并核对 CI 的 `on.pull_request.branches` |
| `open-pull-requests-limit` | 该规则允许同时打开的普通版本更新 PR 数。安全更新有单独的限制 |
| `commit-message.prefix` / `include` | 定义提交消息格式。当前用了 `chore(deps)`、`chore(ci)`、`chore(docker)` 等前缀，Maven 规则还设置了 `include: scope` |
| `groups.<组名>.patterns` | 把匹配依赖合并到一个 PR。 `['*']` 匹配所有符合该规则的更新 |
| `groups.<组名>.update-types` | 限制该组包含的版本类型。Maven 和 Docker 只把 `minor`、`patch` 放进组，主版本升级可以作为单独的 PR |
| `groups.<组名>.applies-to` | 可指定分组用于普通更新或安全更新，默认为 `version-updates` |
| `ignore[].dependency-name` / `versions` / `update-types` | 按依赖名、版本范围或更新类型忽略。当前 Maven 规则按依赖名整组忽略，相关版本由项目的父 POM、BOM 等统一管理 |

[仓库 Dependabot 配置](../../.github/dependabot.yml) · [GitHub 字段参考](https://docs.github.com/en/code-security/reference/supply-chain-security/dependabot-options-reference) · [支持的生态](https://docs.github.com/en/code-security/reference/supply-chain-security/supported-ecosystems-and-repositories)

### 常见改动从哪下手

| 你想做什么 | 找哪个文件或设置 |
| --- | --- |
| 增加一条 CI 验证命令 | 在 `ci.yaml` 里找对应 Job，再把命令放进 `steps[].run`。例如增加一个校验命令，就放在已有校验步骤附近 |
| 让 CI 验证另一个业务服务的镜像 | 找 `build` 中的 `Build representative service image`，并对照 Compose 的服务名 |
| 跑一次真实的中间件初始化 | 在 GitHub 手动运行 `CI`，勾选 `run_k8s_smoke`，查看 `Kubernetes infrastructure smoke` 的日志 |
| 修改机器人检查时间或合并更新的范围 | 改 `dependabot.yml` 对应生态的 `schedule`、`groups` 或 `ignore` |
| 保留这次测试的诊断附件 | 查 `ci.yaml` 中的 `Upload CI diagnostics`，按项目文档配置 `UPLOAD_CI_ARTIFACTS` |

[当前 CI](../../.github/workflows/ci.yaml) · [依赖更新配置](../../.github/dependabot.yml) · [Compose 构建清单](../../docker/docker-compose.yaml) · [Artifact 配置方式](#构建产物)
