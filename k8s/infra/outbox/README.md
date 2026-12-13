# outbox 死信运维（归档 + 巡检）

本目录只放**死信处理**相关的工作负载，outbox 本身的代码在 `tj-common`（`OutboxRelay`），
表结构在 `db/schema.sql`。背景与状态机见 [docs/data/outbox.md](../../../docs/data/outbox.md)。

## 1. 死信怎么产生

`OutboxRelay` 发布事件失败后会按退避重试；累计失败到阈值（默认 6 次）时，把事件复制进
`<db>.outbox_dead_letter`，并把 `outbox_event.status` 置 `2`。四个库各一套：
`tj_pay` / `tj_trade` / `tj_promotion` / `tj_user`。

`outbox_dead_letter` 的关键列：

| 列 | 含义 |
| --- | --- |
| `id` / `trade_no` / `event_type` / `payload` | 原事件标识与负载 |
| `attempts` / `reason` | 累计失败次数、最后一次失败原因 |
| `failed_at` | 转入死信时间 |
| `resolved_at` | **人工处理时间**；`NULL` = 未处理（V3/V4 迁移新增） |
| `resolved_note` | 处理备注，如「重发成功 / 工单 OPS-123」（V3/V4 迁移新增） |

## 2. 处理一条死信

1. 先看巡检结果（只读）：

   ```bash
   mysql --host=tj-mysql --user=root -p -t < scripts/outbox-inspect.sql
   ```

   或在集群里：

   ```bash
   kubectl -n tj exec -it statefulset/tj-mysql -- \
     mysql -uroot -p -t -e "SELECT id,trade_no,event_type,attempts,reason,failed_at FROM tj_pay.outbox_dead_letter WHERE resolved_at IS NULL ORDER BY failed_at DESC LIMIT 20"
   ```

2. 确认原因后二选一：
   - **重发**：把对应 `outbox_event` 的 `status` 置 `0`、`attempts` 置 `0`（必要时重置
     `next_attempt_at`），让 `OutboxRelay` 再扫一次；成功后把死信标记为已处理。
   - **放弃**：直接标记已处理，备注原因与工单号。

   ```sql
   UPDATE `tj_pay`.`outbox_dead_letter`
      SET `resolved_at` = NOW(),
          `resolved_note` = '重发成功 / 工单 OPS-123'
    WHERE `id` = <死信 id>;
   ```

   **未标记 `resolved_at` 的死信永远不会被归档**，会一直出现在巡检结果里。

## 3. 自动归档（本目录的 CronJob）

`archive-cronjob.yaml` 每天 **03:30（Asia/Shanghai）** 执行一次，对四个库做：

1. `REPLACE INTO <db>.outbox_dead_letter_archive SELECT ... WHERE resolved_at < NOW() - INTERVAL 30 DAY`
2. 同条件 `DELETE FROM <db>.outbox_dead_letter`

即：**已处理 + 超过 30 天** 的死信进归档表（结构同死信 + `archived_at`），死信表只留
最近 30 天已处理的和所有未处理的。`REPLACE` 按主键 `id` 覆盖，Job 中途失败可重跑，不会重复。

前置条件：

- 四个服务已执行最新 Flyway 迁移（`V3__outbox_deadletter_resolved.sql`，
  promotion 是 `V4__...`），死信表有 `resolved_at`/`resolved_note`，归档表已建好；
- 集群有 `tj-runtime-secret`（`TJ_MYSQL_USERNAME` / `TJ_MYSQL_PASSWORD`，本地为 root）
  和 `tj-mysql` Service。

手工触发与排错：

```bash
kubectl -n tj create job --from=cronjob/tj-outbox-deadletter-archive \
  tj-outbox-archive-manual-$(date +%s)
kubectl -n tj get jobs -l app.kubernetes.io/name=tj-outbox-deadletter-archive
kubectl -n tj logs job/<job-name>
```

只预演不删除：把 `archive-cronjob.yaml` 里 ConfigMap 的 `DELETE` 换成 `SELECT COUNT(*)`，
或用 `scripts/outbox-archive.sql` 在 mysql 里逐段执行。

## 4. 改保留期

保留期写死在归档 SQL 的 `INTERVAL 30 DAY` 两处（`REPLACE` 与 `DELETE` 各一次，四个库共
8 处）。改的时候**同时改**两处：

- `scripts/outbox-archive.sql`（本地复用 / 手工预演）
- `k8s/infra/outbox/archive-cronjob.yaml` 里的 ConfigMap 内联 SQL

改完 `kubectl kustomize k8s/infra/outbox` 确认清单可渲染，再 apply。
