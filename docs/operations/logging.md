# 日志栈：Loki + Fluent Bit + Grafana

> **状态**：部分过时
> **最后核对**：2026-12-13
> **适用**：`tj` 命名空间 Loki + Fluent Bit + Grafana 日志栈的清单、部署、LogQL 查询、告警与保留期配置；集群侧部署与写入尚未验证。

实现状态：清单**已实现**，静态校验通过；本机 Fluent Bit 4.1 实测发现并已修复三处启动/解析问题（`Label_Keys`、`Timeout`、logback 正则），修复后进程可启动；集群部署、Loki 实际写入、Grafana 数据源均**未验证**。告警规则能加载、能触发，但**送达未配置、未验证**（Alertmanager receiver 为空，Grafana contact point 为占位 URL）。详见「验证状态」与「告警送达」。

## 适用范围

- 适用于 `tj` 命名空间的 kind 本地集群，采集业务与中间件的 stdout 容器日志。
- 只新增日志相关对象（StatefulSet/Deployment/DaemonSet/Service/ConfigMap、集群级 ClusterRole 与 ClusterRoleBinding），不改业务 Deployment 和 Java 代码。
- `k8s/observability/` 下的 Graylog + OpenSearch 保持原样，两套日志栈可以并存，迁移关系见下文。

## 前置条件

- 本机 `kubectl` 可用，集群可访问时能执行 `apply`；集群存在默认 StorageClass（Loki 的 PVC 10Gi 依赖动态供给）。
- 节点能从 Docker Hub 拉取 `grafana/loki:3.5`、`fluent/fluent-bit:4.1`、`grafana/grafana:12.2`。
- 节点存在 `/var/log/containers`（kubelet 为 CRI 创建的容器日志符号链接目录）。
- 选做：提前创建 Grafana 管理员 Secret（见「部署」），否则 Grafana 回落为 `admin/admin`。

## 验证状态

验证时间：2026-12-13 19:15（Windows 本机）。以下为静态检查与本机 Docker 试跑结果，**不代表集群内可用**；集群尚未部署。

### 已通过

- `kubectl kustomize k8s/infra/logging`：退出码 0，生成 14 个资源（2 ServiceAccount、1 ClusterRole、1 ClusterRoleBinding、5 ConfigMap、2 Service、1 Deployment、1 StatefulSet、1 DaemonSet）。`kubectl apply --dry-run=client --validate=false -k k8s/infra/logging` 同样通过（14 个对象 created (dry run)）。
- YAML 语法：`alerts.yaml` 1 + `fluent-bit.yaml` 5 + `grafana.yaml` 4 + `kustomization.yaml` 1 + `loki.yaml` 3 = 14 个文档，PyYAML `safe_load_all` 全部通过。
- `dashboards/*.json` 全部通过 `json.load`；`grafana-dashboards` ConfigMap 可正常生成。

### Fluent Bit 4.1 本机试跑（已修复）

用 `fluent/fluent-bit:4.1`（实际 4.1.2）加载从 `fluent-bit.yaml` 提取的真实配置，并挂载临时 `tail.db` 与日志目录：

1. `[error] [config] kubernetes: unknown configuration property 'label_keys'.` → `filter initialization failed`，进程退出 255。`Label_Keys` 不是 4.1 kubernetes filter 的属性；`Labels On` 已把 Pod 标签放进 `kubernetes.labels`。
2. 删除 `Label_Keys` 后继续启动，`[error] [config] loki: unknown configuration property 'timeout'.` → `output initialization failed`，退出 255。Loki 输出不支持 `Timeout`；删除后输出可初始化（`configured, hostname=loki.tj:3100`），进程保持运行。`Host`/`Port`/`Retry_Limit` 可接受。
3. 对照：`fluent-bit --dry-run` 对同一份配置报 `configuration test is successful`，但它不校验插件属性，**dry-run 通过不等于能启动**。

结论：已删除 `Label_Keys` 与 `Timeout`，修复后进程可启动（本机试跑只验证到「进程能起」，未验证 Loki 写入）。

### 正则匹配（已修复）

仓库中没有 `logback-spring.xml`；实际 console pattern 来自 Nacos 共享配置 `shared-logs.yaml`（由 `k8s/infra/nacos-config-source.yaml` 生成）：

```text
%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] [%X{requestId}] [%X{traceId}] %-5level %logger{36} - %msg%n
```

即每行是 `[线程] [requestId] [traceId]` 三组方括号。`fluent-bit.yaml` 中 `java_logback` 的当前 regex 只匹配两组，实测对实际格式整行不匹配，`time`、`thread`、`requestId`、`traceId`、`level`、`logger`、`message` 全部为空（Fluent Bit 侧保留原始 `log`，不产生解析字段）。只有旧的两组格式（`[线程] [] INFO ...`）能匹配，但此时 `traceId` 为空。

已写入清单的 regex（兼容三组/两组，`requestId` 可选）：

```text
^(?<time>\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}) \[(?<thread>[^\]]*)\] (?:\[(?<requestId>[^\]]*)\] )?\[(?<traceId>[^\]]*)\] (?<level>[A-Z]+)\s+(?<logger>\S+)\s+-\s*(?<message>.*)$
```

已在 node 与 `fluent/fluent-bit:4.1` 验证：三组（MDC 有/无值）和旧两组都能解析出 `time`、`thread`、`requestId?`、`traceId`、`level`、`logger`、`message`；堆栈续行仍不匹配（预期）。

### 未验证

- Loki 实际写入、查询与 compactor 按 7 天删除；`filesystem` 存储在 kind PVC 上的表现。
- Grafana 数据源连通、dashboard 渲染、provisioning 告警规则加载。
- 告警 contact point 的 webhook 地址（当前为 `http://127.0.0.1:9093/...` 占位，Grafana Pod 内不可达）；
  Alertmanager receiver 为空（无 email/webhook），**送达未配置、未验证**，见「告警送达（2026-12-13：未配置，占位）」。
- kind 节点拉取 `grafana/loki:3.5`、`fluent/fluent-bit:4.1`、`grafana/grafana:12.2` 镜像；集群 `apply` 与 rollout。
- 多行堆栈合并；`app` 标签依赖 `app.kubernetes.io/name` 的约定。

### 提醒

logback pattern 与 parser regex 是两份独立配置。改 pattern（调整字段顺序、增删 `%X{...}`）不会让 YAML 校验或 Fluent Bit dry-run 报错，只会让解析字段静默变空；按 `level`、`traceId` 的查询和告警会随之漏数据。变更 pattern 时必须同步更新 `java_logback` regex，并用一条真实样例做匹配验证。

## 验证命令

```powershell
# 语法校验（不需要集群）
kubectl kustomize k8s/infra | Out-Null
kubectl apply --dry-run=client --validate=false -k k8s/infra

# 部署后校验
kubectl -n tj rollout status statefulset/loki --timeout=5m
kubectl -n tj rollout status deployment/grafana --timeout=5m
kubectl -n tj rollout status daemonset/fluent-bit --timeout=5m
kubectl -n tj get pods -o wide | Select-String 'loki|grafana|fluent-bit'

# Loki 自身健康检查（需要先 port-forward，见「Grafana 访问」）
curl.exe -s http://127.0.0.1:3100/ready
curl.exe -s http://127.0.0.1:3100/loki/api/v1/labels
```

`--validate=false` 只做客户端解析与对象构建，因为服务端 schema 校验需要 API Server；集群可达时可去掉该参数。注意这两条命令都不会加载 ConfigMap 内的 Fluent Bit 配置，`Label_Keys`/`Timeout` 这类插件属性错误只有实际启动才暴露（见「验证状态」）。

## 架构

```text
业务 Pod（stdout，logback 文本）
   │  节点上的 /var/log/containers/<pod>_<namespace>_<container>-<id>.log
   ▼
Fluent Bit DaemonSet（每节点 1 个，namespace tj）
   INPUT  tail      Path=/var/log/containers/*_tj_*.log  Parser=cri  DB=/var/lib/fluent-bit/tail.db
   FILTER kubernetes 打命名空间/Pod 等元数据（Merge_Log Off，保留原始 log 字段）
   FILTER parser   Parser=java_logback → time/thread/requestId?/traceId/level/logger/message
   OUTPUT loki     host=loki.tj:3100  labels=app,namespace,level  line_format=json
        │
        ▼
Loki 单体（StatefulSet，1 副本，Service loki.tj:3100）
   filesystem 存储 /var/loki（PVC data-loki-0，10Gi），retention 168h，auth_enabled=false
        ▲
        │ LogQL / HTTP 3100
Grafana（Deployment，1 副本，Service grafana.tj:3000）
   - 数据源：Loki（http://loki.tj:3100，uid=loki）
   - 仪表盘：TJ 文件夹 2 个（文件型 provisioning，ConfigMap grafana-dashboards 挂载）
   - 告警：Grafana 统一告警（provisioning，ConfigMap grafana-alerting 挂载）
```

数据流是单向的：节点日志 → Fluent Bit → Loki → Grafana。Loki 不做索引字段（只索引 `app`/`namespace`/`level` 三个标签），字段检索靠 LogQL 管道或全文匹配。

## 采集范围与字段

- `INPUT tail` 只匹配 `*_tj_*.log`，即只采集 `tj` 命名空间；需要采集其他命名空间时把 `Path` 改成 `/var/log/containers/*.log`，查询侧用 `namespace` 标签过滤。
- `Exclude_Path` 排除 Fluent Bit 自身的 stdout，避免错误日志自我放大。
- `FILTER kubernetes` 使用 `Merge_Log Off`、`Keep_Log On`，因此原始一行日志保留在 `log` 字段，交给 `parser java_logback` 解析。
- `FILTER parser` 的字段解析：共享 logback pattern 是 `[线程] [requestId] [traceId]` 三组方括号；`fluent-bit.yaml` 已改成可选 `requestId` 的三组正则并写入清单（详见「验证状态」）：

  ```text
  ^(?<time>\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}) \[(?<thread>[^\]]*)\] (?:\[(?<requestId>[^\]]*)\] )?\[(?<traceId>[^\]]*)\] (?<level>[A-Z]+)\s+(?<logger>\S+)\s+-\s*(?<message>.*)$
  ```

  三组样例 `2026-12-13 19:00:00.123 [nio-8080-exec-1] [req-1] [9f2c1a7be4d34e0f] INFO  c.t.t.controller.UserController - hello` 可解析为 `thread=nio-8080-exec-1`、`requestId=req-1`、`traceId=9f2c1a7be4d34e0f`、`level=INFO`、`logger=c.t.t.controller.UserController`、`message=hello`；MDC 为空时 `requestId`/`traceId` 为空是正常情况。旧的两组格式仍兼容。
- `OUTPUT loki` 的标签取值：

  | 标签 | 取值来源 |
  | --- | --- |
  | `app` | `$kubernetes['labels']['app.kubernetes.io/name']`（tj 内工作负载均带该标签） |
  | `namespace` | `$kubernetes['namespace_name']` |
  | `level` | 解析出的 `level`（INFO/WARN/ERROR…） |

- `Line_Format json` 让 Loki 里每行是 JSON；解析成功后包含 `time/thread/requestId?/traceId/level/logger/message`、`kubernetes` 元数据和 `stream`。查询里可直接 `| json` 取字段。JSON 行比原始文本大，容量估算见「资源建议」。

## 部署

```powershell
# 1) 命名空间必须先存在（logging 目录本身不创建 Namespace）
kubectl apply -f k8s/infra/namespace.yaml

# 2) 只应用日志栈
kubectl apply -k k8s/infra/logging

# 3) 或者随整个 infra 一起应用（顺序由 k8s/infra/kustomization.yaml 保证：namespace → 存储/中间件 → logging）
kubectl apply -k k8s/infra
```

清单与对象对照：

| 文件 | 对象 |
| --- | --- |
| `k8s/infra/logging/loki.yaml` | ConfigMap `loki-local-config`、StatefulSet `loki`、Service `loki`（3100） |
| `k8s/infra/logging/fluent-bit.yaml` | ServiceAccount `fluent-bit`、ClusterRole/ClusterRoleBinding `tj-fluent-bit-read-pods`、ConfigMap `fluent-bit-config`、DaemonSet `fluent-bit` |
| `k8s/infra/logging/grafana.yaml` | ServiceAccount `grafana`、ConfigMap `grafana-provisioning`、Deployment `grafana`、Service `grafana`（3000） |
| `k8s/infra/logging/alerts.yaml` | ConfigMap `grafana-alerting`（contact point + 告警规则） |
| `k8s/infra/logging/dashboards/*.json` | 由 `configMapGenerator` 生成 ConfigMap `grafana-dashboards` |
| `k8s/infra/logging/kustomization.yaml` | 汇总以上资源，`namespace: tj`，`disableNameSuffixHash: true` |

### Grafana 管理员密码

Grafana 从 Secret `tj-grafana-admin` 读取 `admin-user` / `admin-password`（`optional: true`）。不创建该 Secret 时使用 Grafana 默认 `admin/admin`，只适合本地学习环境。

```powershell
kubectl -n tj create secret generic tj-grafana-admin `
  --from-literal=admin-user=admin `
  --from-literal=admin-password='<替换为强密码>'
# Secret 在 Grafana Pod 启动后创建时，重启一次使环境变量生效
kubectl -n tj rollout restart deployment/grafana
```

Grafana 的 `/var/lib/grafana` 用 emptyDir，Pod 重建后 SQLite 库重建、仪表盘由 provisioning 恢复，管理员账号按 Secret（或默认值）重新初始化。

## Grafana 访问

```powershell
kubectl -n tj port-forward svc/grafana 3000:3000
# 浏览器打开 http://127.0.0.1:3000
# Loki 直连调试
kubectl -n tj port-forward svc/loki 3100:3100
```

- 仪表盘在 **Dashboards → TJ** 文件夹：
  - `TJ 日志 | 按 app 的 ERROR 行数`（uid `tj-logging-errors`）
  - `TJ 日志 | 按 app 日志量 Top 10`（uid `tj-logging-volume`）
- 探索日志用 **Explore**，数据源选 `Loki`。
- 集群内其他 Pod 访问入口是 `loki.tj:3100` 与 `grafana.tj:3000`；NetworkPolicy 只限制入站，同命名空间访问已放行。

## LogQL 示例

```logql
# 按 app 的 ERROR 行数（dashboard ①）
sum by (app) (count_over_time({namespace="tj", level="ERROR"}[5m]))

# 某 app 的日志量 Top 10（dashboard ②）
topk(10, sum by (app) (count_over_time({namespace="tj"}[5m])))

# 按 traceId（全文匹配；traceId 不做标签，避免高基数）
{namespace="tj"} |= "9f2c1a7be4d34e0f"

# 按 traceId（JSON 行结构化匹配）
{namespace="tj"} | json | traceId="9f2c1a7be4d34e0f"

# 某 app 的 ERROR 原文，按原始格式展示
{namespace="tj", app="auth-service", level="ERROR"}
  | json
  | line_format "{{.time}} [{{.thread}}] {{.logger}} - {{.message}}"

# 错误率（5 分钟窗口，ERROR 行数 / 总行数，Grafana 里单位用 percentunit）
sum by (app) (count_over_time({namespace="tj", level="ERROR"}[5m]))
/
sum by (app) (count_over_time({namespace="tj"}[5m]))

# 按级别分布
sum by (level) (count_over_time({namespace="tj"}[1h]))

# 找报错关键字
{namespace="tj"} |~ "(?i)exception|error|timeout" | json | level="ERROR"
```

注意：`traceId` 是解析出的字段而不是标签，按 traceId 查询会扫描一段时间内的 chunk；大范围查询建议先用 `app` 收窄。

## 告警说明

`alerts.yaml` 通过 Grafana 文件型 provisioning 加载（挂载到 `/etc/grafana/provisioning/alerting`），内容：

- Contact point `tj-logging-webhook`：`type=webhook`，URL 为占位 `http://127.0.0.1:9093/tj-grafana-webhook`，请求方法 POST。占位地址在 Grafana Pod 内不可达，属于**待配置**项，需替换为公司告警网关、IM 机器人适配器或 Alertmanager 转发服务的真实地址；**「送达」未验证**（见下「告警送达」）。
- 通知策略：默认 receiver 为该 contact point，`group_wait=30s`，`group_interval=5m`，`repeat_interval=4h`。
- 告警规则（uid `tj-logging-error-lines`）：
  - 查询 A：`sum(count_over_time({namespace="tj", level="ERROR"}[5m]))`，instant 查询，数据源 `loki`；
  - 条件 C：`A > 50`（阈值 reducer 取 Last）；
  - 持续 `for: 5m` 后进入 Firing；
  - 标签 `severity=warning`、`team=tj`；无数据状态 `NoData`，执行错误状态 `Error`。

### 告警送达（2026-12-13：未配置，占位）

**现状：未配置。** 规则能加载、能触发（YAML 静态校验通过；集群内加载与触发待部署后确认），但「送达」未验证、未配置：

- **Grafana contact point 是占位 URL**：`tj-logging-webhook` 的 URL 为
  `http://127.0.0.1:9093/tj-grafana-webhook`，Grafana Pod 内不可达，不是可用的通知通道。
- **Alertmanager 的 receiver 未配置**：`k8s/infra/monitoring/alertmanager.yaml` 的 `receivers`
  只有 `tj-default`，且是空 receiver（无 `webhook_configs`、无 `email_configs`）。Prometheus
  （`prometheus.yml` 的 `alerting.alertmanagers`）与 Loki ruler（`loki.yaml` 的 `ruler.alertmanager_url`）
  都已指向 `alertmanager.tj.svc.cluster.local:9093`，告警能进 Alertmanager 的 API/状态页，但**不外发**。
- **边界**：规则加载（provisioning / `prometheus-rules.yaml`）与触发（Normal → Pending → Firing）
  可验证；**「送达」未验证**——没有 email / webhook 接收端，无法确认有人收到。

将来接入（只写位置和需要的凭据类别，具体值不进仓库）：

| 侧 | 改哪个文件 | 填什么 |
| --- | --- | --- |
| Alertmanager | `k8s/infra/monitoring/alertmanager.yaml`（ConfigMap `alertmanager-config` 的 `alertmanager.yml`） | `receivers[]` 新增：`webhook_configs: [{ url: <告警网关地址>, send_resolved: true }]`，或 `email_configs: [{ to: <收件地址>, from: <发件地址>, smarthost: <SMTP 主机:端口>, auth_username: <账号>, auth_password_file: <挂载的密码文件路径> }]`；再把 `route.receiver` 指向它 |
| Grafana | `k8s/infra/logging/alerts.yaml`（ConfigMap `grafana-alerting`） | `contactPoints[].receivers[].settings.url` 换成真实网关/IM 适配器地址；需要鉴权时加 `authorization` 或 `httpHeader`。Grafana 12.2 OSS 不支持 `type: alertmanager`，仍走 webhook |
| 凭据 | 新建 Secret（名称接入时定） | webhook URL/鉴权 header、SMTP 账号与密码；`auth_password_file` 以文件挂载，或经 `secretKeyRef` 注入 env。**具体值不写进仓库** |

改完 `kubectl apply -k k8s/infra/monitoring` / `-k k8s/infra/logging`，重启 `deployment/alertmanager`
与 `deployment/grafana`。在真实接收端收到告警之前，一律用「占位」「未验证」，不要写「已配置」「已送达」。

修改 webhook 或阈值后：

```powershell
kubectl apply -k k8s/infra/logging
kubectl -n tj rollout restart deployment/grafana   # 确保 provisioning 文件被重新加载
```

验证链路：

1. Grafana → **Alerting → Alert rules** 能看到 `TJ → tj-logging-errors`（provisioned 规则在 UI 中只读）。
2. 在 Explore 执行 `sum(count_over_time({namespace="tj", level="ERROR"}[5m]))` 确认有数据。
3. 临时把阈值改成极小值（例如 1）并重启，制造一条 ERROR 日志，观察规则从 Normal → Pending → Firing；测试后还原。
4. 规则 Firing 后到 contact point 的目标服务确认收到 POST 请求——**当前无法执行**：contact point 是
   占位地址、Alertmanager receiver 为空，送达未配置、未验证（见「告警送达（2026-12-13：未配置，占位）」）。

## 保留期

- Loki `limits_config.retention_period: 168h`（7 天），`reject_old_samples_max_age: 168h`。
- Compactor 已开启 `retention_enabled: true`，每 10 分钟 compaction 一次，`retention_delete_delay: 2h` 后才真正删除过期数据。
- 时间超过 7 天的日志查询不到，属于预期行为；需要更长保留期时同时修改 `retention_period`、`reject_old_samples_max_age` 并评估 PVC 容量。
- 容量由 PVC `data-loki-0`（10Gi）决定；StorageClass 支持 `allowVolumeExpansion` 时可在线扩容：

  ```powershell
  kubectl -n tj patch pvc data-loki-0 -p '{"spec":{"resources":{"requests":{"storage":"20Gi"}}}}'
  ```

## 资源建议

当前清单的 requests/limits（适合 kind 单节点学习环境）：

| 组件 | requests | limits | 说明 |
| --- | --- | --- | --- |
| Loki | 100m / 256Mi | 1Gi（内存） | 单副本 + filesystem，compactor 同进程 |
| Fluent Bit | 100m / 128Mi | 512Mi | 每节点一个，`Mem_Buf_Limit 5MB` 限制缓冲 |
| Grafana | 100m / 128Mi | 512Mi | SQLite + 2 个 dashboard |

估算方法：Loki 的 `Line_Format json` 每行约 1–2KB（含 kubernetes 元数据）。若每天 50 万行、按 1.5KB/行计算约 0.75GB/天，7 天约 5.3GB，10Gi PVC 有余量；每天超过约 130 万行时需要扩 PVC、缩短保留期，或给 Loki 输出加 `remove_keys` 精简元数据。

规模变大后的建议：Loki 提到 500m/1Gi 请求、Grafana 200m/256Mi；节点数增加时 Fluent Bit 按节点线性扩展，`Mem_Buf_Limit` 调大到 10–20MB。

## 与 ELK / Graylog 的替换关系

仓库里已有的日志能力是 `k8s/observability/`（Graylog + OpenSearch + MongoDB），通过 `kubectl apply -k k8s/observability` 手动启用，不在根 kustomization 中。两者对应关系：

| 能力 | 现有 Graylog/ELK | 本栈 |
| --- | --- | --- |
| 采集 | Graylog GELF 输入 / Filebeat | Fluent Bit DaemonSet |
| 存储与索引 | OpenSearch/Elasticsearch（全字段索引） | Loki（仅 `app`/`namespace`/`level` 标签索引） |
| 查询 | Graylog 搜索 / Kibana | Grafana Explore + LogQL |
| 展示 | Graylog Dashboard | Grafana Dashboard（provisioning） |
| 告警 | Graylog Alerts / ElastAlert | Grafana 统一告警 |
| 存储介质 | OpenSearch 数据卷 | Loki PVC（filesystem） |

替换步骤（未验证，需在集群内按步执行）：

1. 先并行部署本栈，用两个 dashboard 和 Explore 核对数据完整性。
2. 业务确认查询、告警可用后，停止向 Graylog 投递（关闭 sidecar/GELF 输出）。
3. 观察一个保留周期后，再下线 `k8s/observability` 中的 Graylog/OpenSearch 对象；数据卷按需导出备份。
4. 保留 `docs/deployment/kubernetes.md` 中的 Graylog 端口说明直到下线完成，避免端口冲突排查信息丢失（本栈只用 3000 与 3100）。

资源上 Loki 比 OpenSearch 轻（单副本 10Gi vs OpenSearch 的 JVM 堆与索引），但代价是全文检索靠扫描，查询范围大时更慢。

## 脱敏约定：日志里不要打 token / 手机号

Loki 会长期保存 tj 的容器 stdout，**日志内容等同于数据泄露面**。约定如下（本次不改 Java 代码，只作为编码规范）：

- 禁止直接打印：access token / refresh token / JWT、`Authorization` / `Cookie` 头、密码与验证码、完整手机号、身份证号、银行卡号、openid/unionid、完整请求体/响应体、SQL 参数中的敏感值。
- 允许打印：用户 ID、订单号、脱敏手机号（`138****1234`）、token 前缀 6 位 + 长度、请求追踪用的 traceId。
- 常见入口需要检查：`GlobalExceptionHandler` 的异常信息与堆栈、HTTP client 拦截器打印的请求头、MyBatis SQL 日志参数、DTO 的 `toString()`、注册/登录/支付相关服务。
- 新增日志评审时按上面的清单过一遍；线上发现违规日志时，先改代码停止打印，历史数据可以等保留期自然过期，也可以通过 Loki 的 delete API 按标签/行过滤发起删除（由 compactor 处理，本栈已配置 `delete_request_store`）。
- 审计用 LogQL（只是发现手段，命中不等于泄露）：

  ```logql
  # 疑似完整手机号
  {namespace="tj"} |~ "1[3-9][0-9]{9}"
  # 疑似令牌
  {namespace="tj"} |~ "(?i)(authorization|bearer|access[_-]?token|refresh[_-]?token)"
  ```

- Grafana 的查看权限要收敛：只给需要排障的人 Viewer，不给 Editor；管理员密码不要用默认值。

## 已知限制

- 多行堆栈：logback 堆栈的每一行是独立记录，续行没有 `level`，不会计入 ERROR 告警；按 traceId / app / 时间窗口查看原始行仍可用。需要合并堆栈时，在业务侧调整 logback 编码或给 Fluent Bit 增加 multiline 解析（本次未实现）。
- 单副本无 HA：Loki 重启或节点故障期间短时无法写入；Fluent Bit `Retry_Limit 5`，长时间不可用会丢弃缓冲。
- `tail.db` 放在 emptyDir：Fluent Bit Pod 重启后从文件末尾继续采集，重启窗口内可能丢少量行。
- `app` 标签依赖 Pod 的 `app.kubernetes.io/name`；tj 内现有工作负载均已带该标签，新增工作负载需保持该约定，否则 `app` 为空、看板上显示为空值。
- 只采集 tj 命名空间（`*_tj_*.log`），其他命名空间日志不进入 Loki。
- Grafana 无持久化（emptyDir）：Pod 重建后 UI 内的临时修改丢失，以 provisioning 文件为准。
- Grafana 与 Loki 的镜像版本固定为 `12.2`、`3.5`、`4.1`，升级时按上游 release notes 校验配置键（本栈未做升级验证）。

## 文件清单

```text
k8s/infra/logging/
├── kustomization.yaml
├── loki.yaml
├── fluent-bit.yaml
├── grafana.yaml
├── alerts.yaml
└── dashboards/
    ├── error-lines-by-app.json
    └── log-volume-top10.json
```
