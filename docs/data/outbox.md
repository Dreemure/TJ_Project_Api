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
- 已接入：trade 的 `pay.success` / `pay.refund.success`、learning 的 `order.pay`、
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
  | `promotion` | `coupon.receive` | `PromotionMqHandler.listenCouponReceive` | 日志 + ACK，不再调 `checkAndCreateUserCoupon` |

- **行为**：header 存在且 `tryConsume` 返回 false → 记日志后正常返回（ACK，不重试），业务不再执行；
  首次则继续原业务。header 缺失 → 每个消费者实例只 WARN 一次，然后照常处理，**不写**
  `processed_event`，完全靠业务状态/唯一键兜底。
- **ACK 语义风险**：`IdempotentConsumer.tryConsume` 在 trade/learning 是独立事务提交的；如果业务随后失败，
  消息会被重投，但重投时已命中 `processed_event` 而直接 ACK，业务失败的那一次不会自动重试。
  trade 靠订单/退款单状态迁移兜底，learning 靠 `mq_consume_record` 认领与 `uk_user_course` 唯一键兜底；
  promotion 用 `TransactionTemplate` 把 `tryConsume` 和发券包在同一事务里，失败一起回滚。若某业务
  失败必须自动重试，应按 promotion 的方式把标记与业务放进同一事务，而不是只调 `tryConsume`。
- **保留与清理**：`ProcessedEventCleaner` 按 `tj.outbox.processed-cleanup-cron`（默认
  `0 20 4 * * ?`，每天 04:20）启动，删除 `processed_at` 早于 `tj.outbox.processed-retention-days`
  （默认 7 天，0=关闭）的记录；单批 1000 条、单次最多 100 批。保留期必须大于最大重投窗口
  （relay 退避 + 人工处理死信的时间），否则超期事件会被当作新事件再消费一次。清理按库分别执行，
  每个库的 `processed_event` 结构相同。

### 4. 已知告警缺口

1. **积压没有告警**：`outbox.pending.due`（Prometheus `outbox_pending_due`）已埋点，但
   `OutboxRelay` 的 `BACKLOG_ALERT_THRESHOLD = 500` 只打 error 日志（每 5s 一轮，会刷屏），
   没有对应告警规则。建议规则：`sum by (application) (outbox_pending_due) > 500 for 5m`。
2. **死信告警依赖未部署的 Prometheus**：`alerts.yaml` 的 `tj-outbox-deadletter` 用
   `outbox_deadletter_total`，而 `k8s/infra/logging` 只 provision 了 Loki 数据源，没有 Prometheus
   与抓取配置，数据源 uid `prometheus` 是占位，接入前该规则会停在 Error。
3. **Loki 死信日志没有告警规则**：Loki ruler 未配置，死信日志只能人工看；一旦
   `outbox_deadletter` 计数器没被采集（服务没暴露 `/actuator/prometheus`、网络策略拦截、
   抓取目标缺失），死信发生也完全无告警。
4. **「退避中」不告警**：积压 gauge 只计 `next_attempt_at <= NOW()`，大量事件在 10s~30m 退避时
   gauge 很低，掩盖故障；`attempts >= 5` 的准死信没有指标。现在的兜底只有巡检 SQL。
5. **死信表没有独立告警**：`outbox_dead_letter` 近 24h 计数只出现在 Grafana 面板，没有
   Grafana Alert rule（它需要 MySQL 数据源 + 服务端 alerting 评估，当前栈都没有）。
6. **relay 自身不可观测**：锁在 Redis、抢锁失败/锁过期没有指标，Redis 抖动导致 relay 停摆时
   只能靠积压增长间接发现，而积压没有告警。没有端到端延迟指标（`created_at` → `status=1`）。
7. **无「已处理」标记**：死信只有 status=2，人工修复/放弃后无法与未处理区分，看板会持续计数；
   目前靠 reason 追加备注的约定，不是结构化字段。
8. **四库各算各的**：没有全局死信视图，巡检与面板都要逐库 UNION；新加带 outbox 的库时
   巡检 SQL、看板 SQL、`schema` 都要同步。
9. **死信表无归档/清理策略**：会持续增长，24h 面板与容量规划都受影响。

### 5. 指标与数据源

| 指标（MeterRegistry） | Prometheus 导出名 | 类型 | 含义 |
| --- | --- | --- | --- |
| `outbox.pending.due` | `outbox_pending_due` | Gauge | status=0 且 `next_attempt_at <= NOW()` 的条数，round 结束前更新 |
| `outbox.deadletter` | `outbox_deadletter_total` | Counter | 转入死信的事件累计数 |

指标名直接取自 `OutboxRelay` 构造函数里的 `Gauge.builder` / `Counter.builder`；服务侧已引入
`micrometer-registry-prometheus`，`management.endpoints.web.exposure.include` 含 `prometheus`，
标签 `application` 来自 `management.metrics.tags.application`。

看板里 `mysql-tj`（四库只读账号）和 `prometheus` 两个数据源 uid 都是**占位**：
`k8s/infra/logging` 只 provision 了 Loki，部署这两个数据源之前相关面板显示 No data 属预期。
死信日志面板用的是现有 Loki，今天就能看。
