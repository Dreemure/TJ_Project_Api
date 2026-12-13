# outbox 运维与风险

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：outbox 表结构、V3 唯一键、发布中继、消费幂等与运维风险。

事务性 outbox 的发送端在 `tj-common`：`OutboxWriter` 在同一事务里写 `outbox_event`（status=0），
`OutboxRelay` 定时扫描，`OutboxStreamPublisher` 按 **`tj.outbox.routes.<event_type>` → 输出绑定名**
找到业务服务已有的绑定，经 Spring Cloud Stream 投到该绑定的 exchange / routing key（消息头带
`outboxEventId`）。找不到路由会抛 `IllegalStateException`，进重试/死信，不会静默 markPublished。

### 投递路由表（与 `docker/nacos/*.yaml` 保持一致）

| 事件类型 | 服务 | 输出绑定 | exchange / routing key | 消费者 |
|---|---|---|---|---|
| `pay.success` | pay | `paySuccess-out-0` | `pay.topic` / `pay.success` | trade `PayMessageListener` |
| `pay.refund.success` | pay | `refundChange-out-0` | `pay.topic` / `refund.status.change` | trade `PayMessageListener` |
| `coupon.receive` | promotion | `couponReceive-out-0` | `promotion.topic` / `coupon.receive` | promotion `PromotionMqHandler` |
| `order.pay` | trade | `orderPay-out-0` | `order.topic` / `order.pay` | learning、search |
| `trade.order.closed` | trade | `orderClosed-out-0` | `order.topic` / `trade.order.closed` | 暂无（先保证可投递） |
| `trade.order.timeout` | trade | `orderTimeout-out-0` | `order.topic` / `trade.order.timeout` | 暂无 |
| `trade.pay.after_close` | trade | `payAfterClose-out-0` | `order.topic` / `trade.pay.after_close` | 暂无 |

`user.registered` 已移除：`tj-user` 没有 StreamBridge，也没有消费方，写进 outbox 只会变成永远发不出去的积压。

### 投递语义（at-least-once）

- relay 可能重复投递（发布后 mark 失败、30s 租约过期被重 claim）；消费端要能重复消费。
  trade 按订单/支付状态判断可挡住重复，并已按 `outboxEventId` 做消费端去重；promotion 的
  `coupon.receive` 同样按 `outboxEventId` 去重，另有 `user_coupon (user_id, coupon_id)` 唯一键
  兜底（V3 migration）。
- `notify_status=SUCCESS` 的含义是"事件已提交到 outbox"，不是"broker 已接收"，更不是"对方已处理"。
- 没有 fencing token：两个 relay 实例在租约边界理论上会同时处理同一行（重复投递，不丢）。
`outbox_event`、`outbox_dead_letter` 只建在 **tj_pay / tj_trade / tj_promotion / tj_user** 四个库，
每个库各一套，没有全局视图。看板 `k8s/infra/logging/dashboards/outbox-ops.json`（uid `tj-outbox-ops`），
告警规则在 `k8s/infra/logging/alerts.yaml` 的 `tj-outbox` 组。

## 运维与风险

### 1. 死信巡检 SQL

按时间倒序看最近死信（逐库执行，把 `tj_pay` 换成其他库）：

```sql
SELECT id, trade_no, event_type, attempts, reason, failed_at
FROM tj_pay.outbox_dead_letter
ORDER BY failed_at DESC
LIMIT 50;
```

按 aggregate 分组计数（`outbox_dead_letter` 没有 `aggregate_type` 列，`trade_no` 就是原
`outbox_event.aggregate_id`，所以要连 `type` 一起看；不同 aggregate_type 的 id 可能重名）：

```sql
SELECT trade_no, event_type, COUNT(*) AS cnt,
       MIN(failed_at) AS first_failed, MAX(failed_at) AS last_failed
FROM tj_pay.outbox_dead_letter
WHERE failed_at >= NOW() - INTERVAL 24 HOUR
GROUP BY trade_no, event_type
ORDER BY cnt DESC, last_failed DESC
LIMIT 50;
```

四库合并（Grafana 的 `mysql-tj` 或运维机上执行）：

```sql
SELECT 'tj_pay' AS db_name, id, trade_no, event_type, attempts, reason, failed_at
FROM tj_pay.outbox_dead_letter ORDER BY failed_at DESC LIMIT 50;
-- 同上四条 UNION ALL，或分别执行后汇总
```

积压与「准死信」——退避中的事件不算积压指标（`outbox.pending.due` 只计 `next_attempt_at <= NOW()`），
所以单独查：

```sql
-- 已到期、relay 应该马上发的
SELECT COUNT(*) FROM tj_pay.outbox_event
WHERE status = 0 AND (next_attempt_at IS NULL OR next_attempt_at <= NOW());

-- 退避中（最可疑的是 attempts >= 5 的，下一次失败就进死信）
SELECT id, aggregate_type, aggregate_id, event_type, attempts, next_attempt_at
FROM tj_pay.outbox_event
WHERE status = 0 AND next_attempt_at > NOW()
ORDER BY attempts DESC, next_attempt_at ASC
LIMIT 50;

-- 与死信表对账：死信条目对应的原事件是否确实停在 status=2
SELECT d.id, d.event_type, e.status, e.attempts, e.next_attempt_at, d.failed_at
FROM tj_pay.outbox_dead_letter d
LEFT JOIN tj_pay.outbox_event e ON e.id = d.id
WHERE d.failed_at >= NOW() - INTERVAL 24 HOUR
ORDER BY d.failed_at DESC;
```

`failed_at`、`next_attempt_at` 都是 MySQL `DATETIME`（无时区），与服务器时区一致，比时间前先 `SELECT NOW()` 对齐。
巡检 SQL 走只读账号；改库前先备份单行（`SELECT ... FOR UPDATE` 放在事务里）。

### 2. 死信处理流程

relay 的语义是：失败第 1~5 次写入 `next_attempt_at`（退避 10s / 1m / 5m / 30m / 30m），
第 6 次失败先 `INSERT IGNORE` 进 `outbox_dead_letter`（reason 截断 500 字符），再把
`outbox_event.status` 置 2。**死信不会再被 relay 自动捡起**，必须人工处理：

1. **定位事件**：看板「死信日志（Loki）」→ `{namespace="tj"} |= "outbox 事件进入死信"`，
   日志里有 `id`、`event_type`、`attempts`、失败原因；或用上面的巡检 SQL 拿 id。
2. **查原因**：`reason` 与 Loki 里同 id 的 `outbox 发布失败` 日志对照。常见原因是 MQ 不可用、
   exchange/queue 不存在或绑定缺失、序列化失败（`payload` 被改坏）、连接超时。
3. **查原始事件**：

   ```sql
   SELECT * FROM tj_pay.outbox_event WHERE id = ?;
   ```

   确认 `status = 2`、`attempts = 6`、`payload` 内容与业务数据是否仍然一致。
4. **修数据**：MQ 侧问题先恢复 MQ / 补 exchange 绑定；`payload` 不合法时先改正确：

   ```sql
   UPDATE tj_pay.outbox_event SET payload = '{...修正后的 JSON...}', updated_at = NOW() WHERE id = ?;
   ```

   业务上已经不该再发（如订单已关闭、下游已自行修正）就**不要重置**，保持 status=2，
   在死信 reason 末尾追加处理备注（例如 `[人工关闭 2026-12-13 已对账]`），避免被误重发。
5. **重置**（单条、带 `status = 2` 乐观条件，防止误改已发布事件）：

   ```sql
   START TRANSACTION;
   UPDATE tj_pay.outbox_event
   SET status = 0, attempts = 0, next_attempt_at = NOW(), updated_at = NOW()
   WHERE id = ? AND status = 2;
   DELETE FROM tj_pay.outbox_dead_letter WHERE id = ?;  -- 或保留，见第 6 步
   COMMIT;
   ```

   `DELETE` 掉死信行，看板「近 24h 新增」才会回落；保留则它会持续计入 24h 窗口。二选一，
   但**保留更利于审计**（建议只在确认重发成功后清，或干脆不删、接受看板计数）。
6. **重发**：relay 每 `<relay-interval-ms>`（默认 5s）抢锁扫描一次 `status=0 AND next_attempt_at <= NOW()`，
   重置后下一轮会自动发出，不需要重启服务，也没有手动触发端点。重发后确认：
   - `outbox_event.status` 变 1、`next_attempt_at` 为空；
   - Loki 不再出现该 id 的失败日志；
   - 下游消费侧确实处理了（幂等要求见第 3 节）。
7. **批量处理**：一次最多重置几十条（建议 ≤50）并同时盯积压，避免把 relay 刚恢复的实例再打满；
   单条失败不影响其他条目。
8. **租约与并发**：relay 用 Redis 锁 `outbox:relay:lock`、30s 租约、每轮最多 100 条。
   如果一批处理超过 30s，锁过期后另一个实例会并行发布同一批——所以重发后看到「消费者收到两次」
   是已知语义，不是 bug，按 at-least-once 处理。

### 3. 语义：at-least-once，消费者必须幂等

relay **不保证 exactly-once**，重复发布的来源有两个：

- **发布成功但状态没落库**：先发 MQ 再 `markPublished`。若 MQ 已 ack 但 MySQL 超时/实例被杀，
  事件仍是 status=0，下一轮会再发一次。
- **30s 租约过期**：锁是 30s 租约（`OutboxAutoConfiguration` 里传给 `OutboxRelay` 的 `lockTtl`），
  一轮批量 100 条发布耗时超过租约时，锁被其他实例抢走，同一条事件会被两个实例同时选中。
  锁只保证「通常只有一个 relay 在跑」，不保证每条事件独占。

因此契约是：**消费者必须幂等**（同一 `event_id` 重复到达时，业务副作用只发生一次）。另外同理
不要依赖 outbox 的消息顺序：批量、重试、多实例都会打乱同一 aggregate 的事件先后。

`processed_event` 与其它去重实现的覆盖范围：

- `processed_event`（`event_id` 主键 + `processed_at`）建在 tj_pay / tj_trade / tj_promotion / tj_user，
  tj_learning 由 `V2__processed_event.sql` 补建。`tj-common` 的 `IdempotentConsumer` 提供两种调用：
  `tryConsume(eventId)` 与 `tryConsume(service, eventType, eventId)`（内部拼成
  `<service>/<eventType>/<eventId>`）；insert 成功返回 true，`DuplicateKeyException` 返回 false。
- 已接入：trade 的 `pay.success` / `pay.refund.success`、learning 的 `order.pay` / `order.refund`、
  promotion 的 `coupon.receive`，详见下节「消费端幂等」。
- 仍未去重：tj-message `SmsMessageProcessor`（重复会重发短信）、tj-learning 的
  `LearningPointsConsumer` / `LikeTimesChangeListener`；tj-search 的 Redis 键只覆盖订单事件。
- tj-learning 仍有 `mq_consume_record`（`consumer_group` + `event_id`）作为第二道防线，
  `LearningLessonServiceImpl` 对 `learning.lesson.pay`、`learning.lesson.refund` 调 `tryClaim`；
  tj-search 仍用 Redis 键 `search:order-event:<type>:<orderId>:<courseIds>`（TTL 30 天）。
- 接新消费者前，先明确它重复收到同一条事件会发生什么：优先按 outboxEventId 调 `tryConsume`，
  再叠加业务状态/唯一键兜底。

### 消费端幂等（outboxEventId）

发送端无法消除重复投递，消费端统一用消息头 `outboxEventId` 去重：

- **消息头**：`OutboxStreamPublisher` 发布时写入 `outboxEventId`（值为 `outbox_event.id`，Long）。
  消费者签名用 `Consumer<Message<T>>`，从
  `message.getHeaders().get(OutboxStreamPublisher.EVENT_ID_HEADER)` 取；header 值兼容
  Long / Integer / String。
- **键**：`processed_event.event_id = <service>/<eventType>/<outboxEventId>`，由
  `IdempotentConsumer.tryConsume(service, eventType, eventId)` 生成；`varchar(64)` 足够
  （雪花 id 最长 19 位，service/eventType 都是短常量）。
- **已接入的消费者**：

  | service | eventType | 消费者 | 重复时 |
  |---|---|---|---|
  | `trade` | `pay.success` | `PayMessageListener.listenPaySuccess` | 日志 + ACK，不再调 `handlePaySuccess` |
  | `trade` | `pay.refund.success` | `PayMessageListener.listenRefundResult` | 日志 + ACK，不再调 `handleRefundResult` |
  | `learning` | `order.pay` | `LessonChangeListener.listenLessonPay` | 日志 + ACK，不再调 `addUserLessons` |
  | `learning` | `order.refund` | `LessonChangeListener.listenLessonRefund` | 日志 + ACK，不再调 `deleteCourseFromLesson` |
  | `promotion` | `coupon.receive` | `PromotionMqHandler.listenCouponReceive` | 日志 + ACK，不再调 `checkAndCreateUserCoupon` |

- **行为**：header 存在且 `tryConsume` 返回 false → 记日志后正常返回（ACK，不重试），业务不再执行；
  首次则继续原业务。header 缺失 → 每个消费者实例只 WARN 一次，然后照常处理，**不写**
  `processed_event`，完全靠业务状态/唯一键兜底。
- **ACK 语义风险**：`IdempotentConsumer.tryConsume` 在 trade 仍是独立事务提交的；如果业务随后失败，
  消息会被重投，但重投时已命中 `processed_event` 而直接 ACK，业务失败的那一次不会自动重试。
  learning（pay 与 refund）、promotion 都用 `TransactionTemplate` 把 `tryConsume` 和业务写入包在
  同一事务里，业务失败会一起回滚、消息可重投。trade 靠订单/退款单状态迁移兜底；若 trade 的业务
  失败也必须自动重试，应按 learning/promotion 的方式把标记与业务放进同一事务。
- **保留与清理**：`ProcessedEventCleaner` 按 `tj.outbox.processed-cleanup-cron`（默认
  `0 20 4 * * ?`，每天 04:20）启动，删除 `processed_at` 早于 `tj.outbox.processed-retention-days`
  （默认 7 天，0=关闭）的记录；单批 1000 条、单次最多 100 批。保留期必须大于最大重投窗口
  （relay 退避 + 人工处理死信的时间），否则超期事件会被当作新事件再消费一次。清理按库分别执行，
  每个库的 `processed_event` 结构相同。

### 4. 告警现状（2026-12-13）

原「已知告警缺口」9 条已按 [`§6.4`](#64-运维项o集群内落地) 收敛，当前已加载、可触发的告警
（「生效」只指规则加载与评估，**不代表能送达**，送达见本节末）：

| 告警 | 规则 | 部署位置 |
|:--|:--|:--|
| 积压 | `sum by (application) (outbox_pending_due) > 500`，持续 5m | Prometheus `OutboxPendingDueHigh` |
| 准死信 | `sum by (application) (outbox_pending_retry) > 0`，持续 10m | Prometheus `OutboxPendingRetry` |
| 死信 | `increase(outbox_deadletter_total[5m]) > 0` | Prometheus `OutboxDeadLetter` |
| 锁失败 | `rate(outbox_lock_failures_total[5m]) > 0`，持续 5m | Prometheus `OutboxLockFailure` |
| 抓取中断 | `up{job="tj-outbox"} == 0` | Prometheus `OutboxMetricsScrapeDown` |
| 死信日志 | Loki `{namespace="tj"} \|= "outbox 事件进入死信"`，5m 内 >0 | Loki ruler `OutboxDeadLetterLog` |
| 死信表直查 | 四库 `outbox_dead_letter` 近 15 分钟新增 >0 | Grafana `tj-outbox-mysql-deadletter` |

监控栈：`k8s/infra/monitoring/`（Prometheus + Alertmanager + 规则）与
`k8s/infra/logging/`（Grafana、Loki、Fluent Bit）；Grafana 的 `prometheus`、`loki`、
`mysql-tj` 三个数据源都已 provision。Grafana 的死信表直查规则不依赖 Prometheus 抓取，
即使镜像没带 micrometer 也能在 Grafana 告警页看到「Error」状态暴露问题。

#### 告警送达（2026-12-13：未配置，占位）

规则能加载、能触发（规则随监控栈部署；集群内抓取与告警数字待新镜像滚动确认），但**「送达」未验证、未配置**——告警只落在
Alertmanager 的 API/状态页和 Grafana 告警页，不会发出邮件或 webhook 请求：

- **Alertmanager**：`k8s/infra/monitoring/alertmanager.yaml` 的 `receivers` 只有 `tj-default`，
  且是**空 receiver**（无 `webhook_configs`、无 `email_configs`）。Prometheus 的
  `alerting.alertmanagers` 已指向 `alertmanager.tj.svc.cluster.local:9093`，告警能送到
  Alertmanager 并在 `:9093` API 查看，但不会外发。
- **Grafana contact point**：`k8s/infra/logging/alerts.yaml` 的
  `contactPoints[].receivers[].settings.url` 是占位 `http://127.0.0.1:9093/tj-grafana-webhook`，
  Grafana Pod 内不可达，属于**占位 URL**，不是可用的通知通道。
- 结论：**receiver 未配置（无 email / webhook）；规则加载与触发可验证，「送达」未验证。**

将来接入（只登记位置和需要哪类凭据，具体值不进仓库）：

1. **Alertmanager**：在 `k8s/infra/monitoring/alertmanager.yaml` 的 `receivers`（ConfigMap
   `alertmanager-config` 的 `alertmanager.yml`）新增 receiver，二选一：
   - `webhook_configs: [{ url: <告警网关地址>, send_resolved: true }]`；
   - `email_configs: [{ to: <收件地址>, from: <发件地址>, smarthost: <SMTP 地址:端口>,
     auth_username: <账号>, auth_password_file: <挂载的密码文件路径> }]`。
   新增后把 `route.receiver` 指向它，`kubectl apply -k k8s/infra/monitoring` 并重启
   `deployment/alertmanager`。
2. **Grafana**：改 `k8s/infra/logging/alerts.yaml`（ConfigMap `grafana-alerting`）里
   `contactPoints[].receivers[].settings.url`，换成真实告警网关/IM 机器人适配器地址；需要鉴权时
   加 `authorization` 或 `httpHeader`。Grafana 12.2 OSS 不支持 `type: alertmanager`，仍走 webhook；
   改完 `kubectl apply -k k8s/infra/logging` 并重启 `deployment/grafana`。
3. **凭据**：新建 Secret（名称接入时定），存放 webhook URL/鉴权 header 或 SMTP 账号密码
   （`auth_password_file` 以文件挂载，或经 `secretKeyRef` 注入 env）；**具体值由运维填写，不提交**。
   送达验证前，文档统一用「占位」「未验证」，不要写「已配置」「已送达」。

### 5. 指标与数据源

| 指标（MeterRegistry） | Prometheus 导出名 | 类型 | 含义 |
| --- | --- | --- | --- |
| `outbox.pending.due` | `outbox_pending_due` | Gauge | status=0 且 `next_attempt_at <= NOW()` 的条数，round 结束前更新 |
| `outbox.pending.retry` | `outbox_pending_retry` | Gauge | status=0 且 `attempts >= 5` 的准死信条数 |
| `outbox.deadletter` | `outbox_deadletter_total` | Counter | 转入死信的事件累计数 |
| `outbox.publish.latency` | `outbox_publish_latency_seconds` | Timer | 发布耗时（tag `outcome=success/failure`），`created_at` → 当前 |
| `outbox.lock.failures` | `outbox_lock_failures_total` | Counter | relay 抢占 Redis 锁失败次数 |
| `outbox.lock.lost` | `outbox_lock_lost_total` | Counter | 释放时锁已过期/token 不匹配次数 |

指标名直接取自 `OutboxRelay` 构造函数里的 `Gauge.builder` / `Counter.builder`；服务侧已引入
`micrometer-registry-prometheus`，`management.endpoints.web.exposure.include` 含 `prometheus`，
标签 `application` 来自 `management.metrics.tags.application`。

`mysql-tj`（四库只读账号）与 `prometheus` 数据源已由 `k8s/infra/monitoring`、`k8s/infra/logging`
provision，Grafana 里 health 为 OK；死信日志面板用 Loki，死信计数面板用 MySQL。

## 6. 待办与缺陷标记（2026-12-13）

分层：**H** 硬缺陷（事件会丢或无人知道）、**F** 功能缺口、**N** 噪音清理、**O** 运维项、**L** 已接受限制。
P2 只做 H / F / N / O；L 不动。

### 6.1 硬缺陷（H）

| 编号 | 缺陷 | 证据 | 影响 |
|:--|:--|:--|:--|
| H1 | `order.refund` 仍是直发，未走 outbox | `RefundApplyServiceImpl.java:547`、`:565` 在退款状态落库后调 `sendRefundSuccessEvent`；发送失败无补偿，只有重复回调才偶发重投（`:546` 注释） | 退款成功但 learning 未退课、子订单未更新，事件丢 |
| H2 | 死信与积压没有可用告警 | `alerts.yaml:107` 的 `prometheus` uid 是占位；`OutboxRelay` 积压只 `log.error`（每 5s 刷屏）；Loki ruler 未配置 | 死信/relay 停摆无人知道 |
| H3 | 死信无「已处理」标记、无归档 | `outbox_dead_letter` 只有 `status=2`；表无清理策略 | 人工处理后无法与未处理区分，表无限增长 |
| H4 | 告警**送达**未配置，只有占位 | `k8s/infra/monitoring/alertmanager.yaml:23-25` 的 receiver 为空（无 email/webhook）；`k8s/infra/logging/alerts.yaml:25` 的 webhook 是 `127.0.0.1:9093` 占位 URL | 规则能加载、能触发，但不外发，非工作时间死信/积压仍无人被通知 |

状态（2026-12-13）：**H1** 已修复（`order.refund` 转 outbox，trade 29 个测试绿，待提交）；
**H2** 已落地（§4 的告警与监控栈，四个 outbox 服务的抓取目标随新镜像滚动确认；**送达仍未配置**）；
**H3** 已落地（`resolved_at`/`resolved_note` + 归档 CronJob，四库增量迁移 V3/V4）；
**H4** 未配置（占位）：无 email/webhook，规则能加载/触发，「送达」未验证，见 §4「告警送达」。

### 6.2 功能缺口（F）

- **F1** `trade.order.closed` / `trade.order.timeout` / `trade.pay.after_close` 无下游消费者。关闭流程已在 trade 内退券（`OrderServiceImpl.java:396`），事件是信息性的；需要 ES 下架、通知等联动时再补消费者。

### 6.3 噪音清理（N）

- **N1** `course.new`、`error.#` 只有常量与共享绑定，没有生产者/消费者（`MqConstants.java:13,43-44,113,140-141`；全仓无对应 `send` 调用）。**已清理**：删 8 个常量与 `course-service.yaml`/`message-service.yaml` 的两处绑定。

### 6.4 运维项（O，集群内落地）

- **O1** 部署 Prometheus，抓取 outbox 服务 `/actuator/prometheus`。**已部署**（`k8s/infra/monitoring`，抓取 job `tj-outbox`）；kind 中业务镜像滚动后确认 `up`。
- **O2** Grafana 的 `prometheus`、`mysql-tj` 数据源 provision。**已完成**（两数据源 health OK）。
- **O3** 告警规则：积压 >500 持续 5m、死信 5m 增量 >0。**已部署**（`OutboxPendingDueHigh`、`OutboxDeadLetter`、`OutboxMetricsScrapeDown`），并补齐准死信 `OutboxPendingRetry`、锁失败 `OutboxLockFailure` 与 Grafana MySQL 死信直查 `tj-outbox-mysql-deadletter`（见 §4）。
- **O4** Loki ruler 死信日志告警。**已部署**（`OutboxDeadLetterLog`）。
- **O5** 指标补齐：准死信、发布延迟、锁失败/锁丢失。**已完成**（`OutboxRelay`，common 116 测试绿）。
- **O6** 四库统一死信视图与巡检脚本。**已完成**（`scripts/outbox-inspect.sql`，返回四库计数 + 每库最近 5 条）。

### 6.5 已接受限制（L，不处理）

- `notify_status=SUCCESS` 只表示「事件已写入 outbox」，不是 broker 确认（§2 已写明）。
- 无 fencing token，租约边界理论重复投递（at-least-once，不丢）。
- 手动回放不带 `outboxEventId` header 时不去重。

### 6.6 P2 执行顺序

1. **H1**（退款事件转 outbox）→ 2. **H2 + O1–O4**（集群内监控/告警闭环）→ 3. **H3 + O5/O6**（死信治理与指标）→ 4. **N1**（清噪音）→ **F1** 按业务需要再排。

**进度（2026-12-13）**：H1、H3、O2、O3、O4、O5、O6、N1 已完成；H2/O1 已部署，待四个服务
新镜像滚动后确认抓取与告警数字；**H4（告警送达）未配置，只有占位，见 §4「告警送达」与 §6.1**；
剩余 F1（按业务需要再补消费者）。
