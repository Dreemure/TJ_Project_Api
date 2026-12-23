# outbox 运维与风险

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：outbox 表结构、RabbitMQ 发布确认、消费幂等与故障处理。

事务性 outbox 的发送端在 `tj-common`：`OutboxWriter` 在同一事务里写 `outbox_event`（status=0），
`OutboxRelay` 定时扫描，`OutboxStreamPublisher` 按 **`tj.outbox.routes.<event_type>` → 输出绑定名**
找到业务服务已有的绑定，经 Spring Cloud Stream 投到该绑定的 exchange / routing key（消息头带
`outboxEventId`）。RabbitMQ 正向确认且未退回消息时，Relay 才调用 `markPublished` 把状态改为 `1`。

## 发布确认与 CorrelationData

`CorrelationData` 是生产者进程内跟踪本次发送的 Java 对象。发布器把它放进 Spring 消息头
`AmqpHeaders.PUBLISH_CONFIRM_CORRELATION`，由 Rabbit Binder 取出并交给 Spring AMQP。
Spring AMQP 在本地按 AMQP 通道的发布序号登记这个对象。收到 ACK 或 NACK 后，按序号找到原对象并完成其
`Future`。收到退回时，按退回消息的关联 ID 把结果写入同一对象的 `returned` 字段。
发布器先用 `getFuture()` 等待确认，再用 `getReturned()` 检查是否发生退回。
[Spring Cloud Stream 发布确认](https://docs.spring.io/spring-cloud-stream/reference/5.0/rabbit/rabbit_overview/publisher-confirms.html)

| 编号 | 标识什么 | 重试时怎么用 |
| --- | --- | --- |
| `CorrelationData.id` | 一次发送尝试。Spring AMQP 使用该 UUID 关联退回的消息。 | 每次发送都创建新对象和新 UUID，回执归属于各自的尝试。 |
| `outboxEventId` | 一条 Outbox 事件。取自 `outbox_event.id`，随业务消息发给消费者。 | 同一条事件重发时沿用原 ID，消费端据此去重。 |

比如 `pay.success` 的事件 ID 是 `9001`，首次发送用确认编号 A，超时后重发用确认编号 B。
如果 A 实际已经入队，两次消息头里的 `outboxEventId` 都是 `9001`，消费者只能让业务生效一次。

| 发布结果 | Relay 的处理 |
| --- | --- |
| `StreamBridge.send()` 返回 `true` | 表示发送调用已被框架接受，继续等待 RabbitMQ 回执。 |
| 收到正向发布确认（ACK），`getReturned()` 为空 | 更新 `outbox_event.status=1`。 |
| 收到退回（Return） | 缺少匹配队列，即使同时收到 ACK 也按发布失败处理，安排重试。 |
| `send()` 返回 `false` 或抛异常，收到 NACK，或等待确认超时 | 安排重试，重试耗尽后写入 MySQL 的 `outbox_dead_letter`。 |
| RabbitMQ 已确认，但 MySQL 回写失败 | 结束本轮，未成功回写的记录后续按原 ID 重发。这次不计入发布失败次数。 |

普通 RabbitMQ 交换机里的消息没有匹配到队列时，Broker 仍可能发 ACK，开启 mandatory 投递后才会把消息退回。
因此发布确认和退回要一起检查。收到正向确认且未退回，只说明发布达到了 Broker 的确认条件。
要检查订单、发券或退课是否完成，查消费服务的业务状态和消费记录。需要多个消费组时，部署验证应逐个检查队列绑定。
[RabbitMQ 发布确认与退回](https://www.rabbitmq.com/docs/3.13/confirms#when-publishes-are-confirmed)

支付、交易和促销服务的 RabbitMQ 连接使用 `publisher-confirm-type: correlated` 和 `publisher-returns: true`。
Outbox 输出绑定启用 `use-confirm-header: true`，Rabbit Binder 对这些发布使用 mandatory。缺少目标交换机或确认配置时，
发布器按失败处理。Docker 的 Nacos 配置和 K8s 的 Nacos 配置源同步维护这些设置。

部署验证覆盖正常路由、无法路由、确认超时和确认后 MySQL 回写失败四种情况。
旧版本遗留的 `status=1` 记录仅表明当时的发送调用成功。发现下游结果缺失时，先按业务单号核对，
再决定是否用原事件 ID 补发。

## MQ 与定时任务的分工

| 要解决的问题 | 由谁负责 |
| --- | --- |
| 业务变化后必须有事件可发 | MySQL 本地事务同时提交业务更新和 `outbox_event`。 |
| 事件还没成功发进 RabbitMQ | 服务内的 `OutboxRelay` 由 Spring `@Scheduled` 触发，扫描到期记录并沿用事件 ID 重试。耗尽次数后查 MySQL 的 `outbox_dead_letter`。 |
| 消息已入队，业务处理报错 | SCSt 对消费异常做有限次数重试。用项目共享的死信配置时，最终失败的消息进入 RabbitMQ 死信队列。消费端用 `processed_event` 和业务状态去重。 |
| 到期再查订单支付结果 | 交易服务通过 `delay.order.query` 延迟查单，根据支付状态决定再次查询或超时关单。延迟交换机需要 Broker 安装并启用对应插件。 |
| 支付渠道漏回调或结果未知 | PowerJob 支付、退款对账任务主动查询渠道。已落在 Outbox 的事件由 Relay 接着发送。 |

消费重试和死信处理见 [MQ 文档](mq.md#15-重试死信和消费幂等)。

延迟查单部署前需要核对两处配置。当前生产绑定把 `trade.delay.topic` 声明为延迟交换机，消费绑定没有同样的声明。
仓库里的 K8s RabbitMQ 镜像也没有配置延迟插件。两项都对齐后，再验证延迟消息能按时进入查单队列。
[交易绑定](../../docker/nacos/trade-service.yaml) · [K8s RabbitMQ 清单](../../k8s/infra/middleware.yaml)

### 投递路由表（与 `docker/nacos/*.yaml` 保持一致）

| 事件类型 | 服务 | 输出绑定 | exchange / routing key | 消费者 |
|---|---|---|---|---|
| `pay.success` | pay | `paySuccess-out-0` | `pay.topic` / `pay.success` | trade `PayMessageListener` |
| `pay.refund.success` | pay | `refundChange-out-0` | `pay.topic` / `refund.status.change` | trade `PayMessageListener` |
| `coupon.receive` | promotion | `couponReceive-out-0` | `promotion.topic` / `coupon.receive` | promotion `PromotionMqHandler` |
| `order.pay` | trade | `orderPay-out-0` | `order.topic` / `order.pay` | learning、search |
| `order.refund` | trade | `orderRefund-out-0` | `order.topic` / `order.refund` | learning、search |
| `trade.pay.after_close` | trade | `payAfterClose-out-0` | `order.topic` / `trade.pay.after_close` | 运维处理队列 `order.topic.trade.pay.after_close.ops` |

关键输出绑定用 `required-groups` 预先声明带精确 routing key 的持久队列，消费者暂时离线时也可积压消息。`trade.order.closed` 和
`trade.order.timeout` 保留旧记录的输出绑定。现在关单在原业务流程内更新状态并退券，停止追加这两种事件。
旧事件若找不到任何匹配队列，会沿用现有的退回、重试与死信流程。`user.registered` 已停止写入 Outbox。

#### 已关单后收到支付成功

`trade.pay.after_close` 会进入持久队列 `order.topic.trade.pay.after_close.ops`，由运维核对，当前没有自动退款消费者。
按消息里的 `orderId` 和 `payOrderNo` 对照订单、渠道到账和已有退款记录。确认处置结果并留档后，再确认这条消息。
普通退款接口只接受可退款状态的订单，已关单补偿需要按实际渠道结果处理。
重复消息可按同一 `outboxEventId` 查处置记录，避免对同一笔支付重复退款。

`notify_status=SUCCESS` 表示业务已把事件交给 Outbox。发布结果看 `outbox_event.status`，消费结果看下游业务状态和消费记录。

## 运维与风险

### 1. 死信巡检 SQL

`tj_pay`、`tj_trade`、`tj_promotion` 和 `tj_user` 各有自己的 `outbox_event` 和 `outbox_dead_letter` 表。
以下单库示例使用 `tj_pay`。需要汇总四库时，使用 [Outbox 巡检脚本](../../scripts/outbox-inspect.sql)。

按失败时间倒序查最近死信，同时查看处理时间和处理备注。

```sql
SELECT id, trade_no, event_type, attempts, reason, failed_at, resolved_at, resolved_note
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

到期积压包含待发布且已到重试时间的事件，也包含首次待发布的事件。退避中的事件可以单独查询。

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

`failed_at`、`next_attempt_at` 都是 MySQL `DATETIME`。比较时间时，先用 `SELECT NOW()` 核对数据库当前时间。
巡检使用只读账号。需要改库时先留存原记录，并在事务里用 `SELECT ... FOR UPDATE` 锁定要改的行。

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
4. **修复原因**。RabbitMQ 不可用时先恢复服务，路由问题先补齐绑定。需要修正 `payload` 时，按业务数据核对后只更新对应死信事件。

   ```sql
   UPDATE tj_pay.outbox_event
   SET payload = '{...修正后的 JSON...}', updated_at = NOW()
   WHERE id = ? AND status = 2;
   ```

5. **重发或关闭**。确认业务仍需要补发时，把原事件改回待发布。若下游已修正或业务已关闭，保留 `status=2` 并登记处置结论。

   ```sql
   UPDATE tj_pay.outbox_event
   SET status = 0, attempts = 0, next_attempt_at = NOW(), updated_at = NOW()
   WHERE id = ? AND status = 2;
   ```

6. **核对结果**。Relay 一轮结束后默认等待 5 秒，再查到期的待发布记录。`outbox_event.status=1`
   表示已收到发布确认。用原事件 ID 查下游业务结果和消费记录，发布再次失败时用同一 ID 查最新的 Relay 日志。
   批量恢复时先分小批重置并观察积压。
7. **记录处置结论**。确认补发完成或人工关闭后，在 `outbox_dead_letter` 写入 `resolved_at` 和 `resolved_note`，
   保留原始 `reason`。归档任务搬移已处理超过 30 天的记录，未处理的记录留在死信表。
   [死信归档说明](../../k8s/infra/outbox/README.md)

#### Relay 的轮询与租约

配置了 Redis 时，同服务实例通过 `outbox:relay:lock:<spring.application.name>` 协调扫描，默认租约 30 秒。
`tj.outbox.relay-round-budget-ms` 默认 20 秒，Relay 每次开始发送前检查本轮时间预算，剩余事件留到下一轮。
`tj.outbox.publish-confirm-timeout-ms` 默认 5 秒，单独限制等待一条发布确认的时间。配置要求两者之和小于租约。
释放租约时用 Lua 原子校验 token 并删除锁。
[Relay 实现](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Outbox/OutboxRelay.java) · [配置校验](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Outbox/OutboxAutoConfiguration.java)

### 3. 语义：at-least-once，消费者必须幂等

relay **不保证 exactly-once**，重复发布的来源有两个：

- **发布成功但状态没落库**：先发 MQ 再 `markPublished`。若 MQ 已 ack 但 MySQL 超时/实例被杀，
  事件仍是 status=0，下一轮会再发一次。
- **租约到期后重新扫描**：例如实例 A 暂停时租约到期，实例 B 拿到锁后扫描仍未发布的事件。
  如果 A 已经发过这条消息，消费者可能收到两次。因此 Redis 锁负责协调扫描，消费者仍需去重。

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
  再根据业务状态或唯一键防止重复写入。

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
  `processed_event`，由业务状态或唯一键识别重复处理。
- **去重记录与业务同一事务**：trade、learning 和 promotion 的上述消费者用 `TransactionTemplate` 把
  `tryConsume` 和业务写入一起提交。业务失败会回滚本次去重记录，同一条消息重投时仍可再次处理。
- **保留与清理**：`ProcessedEventCleaner` 按 `tj.outbox.processed-cleanup-cron`（默认
  `0 20 4 * * ?`，每天 04:20）启动，删除 `processed_at` 早于 `tj.outbox.processed-retention-days`
  （默认 7 天，0=关闭）的记录；单批 1000 条、单次最多 100 批。保留期必须大于最大重投窗口
  （relay 退避 + 人工处理死信的时间），否则超期事件会被当作新事件再消费一次。清理按库分别执行，
  每个库的 `processed_event` 结构相同。

### 4. 告警与通知

仓库已提供下列告警规则。业务服务更新镜像后，仍需在目标集群核对 Prometheus 抓取状态和告警是否按预期触发。
Grafana 的 MySQL 死信直查规则可单独检查死信表。

| 告警 | 规则 | 部署位置 |
|:--|:--|:--|
| 积压 | `sum by (application) (outbox_pending_due) > 500`，持续 5m | Prometheus `OutboxPendingDueHigh` |
| 准死信 | `sum by (application) (outbox_pending_retry) > 0`，持续 10m | Prometheus `OutboxPendingRetry` |
| 死信 | `increase(outbox_deadletter_total[5m]) > 0` | Prometheus `OutboxDeadLetter` |
| 锁失败 | `rate(outbox_lock_failures_total[5m]) > 0`，持续 5m | Prometheus `OutboxLockFailure` |
| 抓取中断 | `up{job="tj-outbox"} == 0` | Prometheus `OutboxMetricsScrapeDown` |
| 死信日志 | Loki `{namespace="tj"} \|= "outbox 事件进入死信"`，5m 内 >0 | Loki ruler `OutboxDeadLetterLog` |
| 死信表直查 | 四库 `outbox_dead_letter` 近 15 分钟新增 >0 | Grafana `tj-outbox-mysql-deadletter` |

[Prometheus 规则](../../k8s/infra/monitoring/prometheus-rules.yaml) · [Loki 规则](../../k8s/infra/logging/loki-rules.yaml) · [Grafana 规则](../../k8s/infra/logging/alerts.yaml)

#### 告警送达待配置

Prometheus 和 Loki 的告警可以在 Alertmanager 查看，Grafana 的规则在 Grafana 告警页查看。仓库里的 Alertmanager 接收器
`tj-default` 为空，Grafana 联系点的 webhook 是占位地址。**邮件或 webhook 通知待配置，端到端送达待验证。**
[告警接收器与凭据配置](../operations/logging.md#告警送达2026-12-13未配置占位)

### 5. 指标与数据源

| 指标（MeterRegistry） | Prometheus 导出名 | 类型 | 含义 |
| --- | --- | --- | --- |
| `outbox.pending.due` | `outbox_pending_due` | Gauge | `status=0` 且 `next_attempt_at` 为空或已到期的条数，每轮扫描时更新 |
| `outbox.pending.retry` | `outbox_pending_retry` | Gauge | status=0 且 `attempts >= 5` 的准死信条数 |
| `outbox.deadletter` | `outbox_deadletter_total` | Counter | 转入死信的事件累计数 |
| `outbox.publish.latency` | `outbox_publish_latency_seconds` | Timer | 发布耗时（tag `outcome=success/failure`），`created_at` → 当前 |
| `outbox.lock.failures` | `outbox_lock_failures_total` | Counter | relay 抢占 Redis 锁失败次数 |
| `outbox.lock.lost` | `outbox_lock_lost_total` | Counter | 释放时锁已过期/token 不匹配次数 |

Prometheus 的 `tj-outbox` 抓取任务读取各服务的 `/actuator/prometheus`。Grafana 的 Outbox 看板用 Prometheus
展示积压和发布指标，用 Loki 查看失败日志，并通过 MySQL 只读数据源查询四库死信。
[Prometheus 抓取配置](../../k8s/infra/monitoring/prometheus-config.yaml) · [Outbox 看板](../../k8s/infra/logging/dashboards/outbox-ops.json)
