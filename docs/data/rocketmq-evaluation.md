# 如果换成 RocketMQ：这个项目能得到什么

> **状态**：历史记录（评估结论：暂不迁移，保留原评估结论）
> **最后核对**：2026-12-13
> **适用**：RocketMQ 与 RabbitMQ 的收益/成本对比、迁移路线和当时结论；当前决定暂不迁移，正文记录当时的评估过程。
> **现行实现**：项目继续使用 Spring Cloud Stream、RabbitMQ 和 MySQL Outbox。发布确认、订单延迟查单与渠道对账的分工见 [Outbox 文档](outbox.md#mq-与定时任务的分工)。

> 定位：评估文档，不是迁移方案。结论先行——**收益集中在顺序消息、延迟消息、事务消息、堆积能力和排障**；成本中等，适合渐进替换，不建议一次性全量迁移。
>
> 评估涉及：Spring Cloud Stream + RabbitMQ 3.12、轮询 Outbox、Redis Stream 审计、Canal 同步 Elasticsearch，以及 PowerJob 定时任务。现行 Relay 使用 `StreamBridge` 发布。

## 1. 评估时的 MQ 用法盘点

| 场景 | 评估时的实现 | 当时的约束 |
|:--|:--|:--|
| 支付/退款成功 | outbox → RabbitMQ（`pay.success`、`pay.refund.success`） | 事件无顺序保证；失败靠 relay 重试 |
| 订单关闭/超时 | outbox（`trade.order.closed`/`trade.order.timeout`） | 超时依赖扫描/定时任务，精度取决于调度 |
| 发券/核销 | outbox（`promotion.coupon.issued`/`used`） | 同一用户券的并发事件可能乱序 |
| 审计事件 | Redis Stream（`audit:events`） | 轻量、无需 MQ，但无 MQ 的重试/轨迹/死信 |
| 搜索同步 | canal → ES | 与 MQ 无关，迁移不影响 |
| 定时任务 | PowerJob | 与 MQ 无关 |

当时评估的重点是 MQ 能否承担更多的延迟触发、消费重试和排查工作。数据库事务负责确保业务状态和 Outbox 事件一起提交，渠道对账负责查询支付平台的真实结果，这两类职责独立于 MQ 选型。

## 2. RocketMQ 能带来的具体提升

### 2.1 顺序消息：同一订单/同一用户券天然串行

- 现状：RabbitMQ 要保证顺序，必须“单队列 + 单消费者 + 单线程”，吞吐和可用性都受限；多个消费者并行时，`trade.order.closed` 与 `trade.order.timeout` 可能乱序到达，下游要用版本号或状态机判断是否接受旧事件。
- RocketMQ：按 `orderId`/`userCouponId` 选队列（`MessageQueueSelector`），同一 key 进同一队列，**队列内严格 FIFO**，消费端多线程也不乱序。
- 对本项目：订单状态流转、优惠券核销、退款状态机可以去掉“最终状态覆盖”的防御逻辑，事件语义更直接。

### 2.2 延迟/定时消息：关单不再依赖扫表或 PowerJob

- 现状：订单超时靠定时任务扫描（或 PowerJob 调度），精度取决于扫描周期；大表扫描有成本。
- RocketMQ 5.x：支持**任意时间延迟消息**（4.x 是 18 个固定等级），下单时发一条 `delayTime=30m` 的关单消息，到点投递；取消订单时按 msgId 撤回（或消费端判状态幂等）。
- 对本项目：`trade.order.timeout` 可以从“定时扫描 + 状态判断”变成“延迟消息 + 状态判断”，**扫表压力归零**，关单精度到秒级；PowerJob 只保留真正的批处理任务。

### 2.3 事务消息：outbox 可以更薄，但不能完全去掉

- 现状：本地事务写业务表 + outbox 表，relay 定时扫表发 MQ，消费端幂等——这是标准的 outbox 模式，正确但**有扫表延迟**（默认秒级）和 relay 单点。
- RocketMQ 事务消息：先发半消息 → 执行本地事务 → commit/rollback； broker 回查本地事务状态。可以把“业务写 + 发消息”合并成一次事务语义，**去掉 relay 扫表**。
- 但要注意：事务消息解决的是“发没发出去”，**不解决重复消费**，消费端幂等表（`processed_event`）仍然要保留；回查接口也要按业务主键实现。
- 对本项目：pay/trade 这类“本地事务 + 必须发出事件”的场景适合；promotion 发券量大、事务短，也可用；audit 这种“允许丢一点”的场景没必要上事务消息。

### 2.4 重试与死信：消费失败有标准出口

- 现状：RabbitMQ 的重试要靠 `spring.rabbitmq.listener.simple.retry` 或手写；失败消息容易反复投递或进不了死信。
- RocketMQ：消费失败自动重试（默认 16 次，指数退避），超过后进 `%DLQ%<consumerGroup>`；控制台可查、可重发。
- 对本项目：支付回调、退款、发券这些“不能丢”的消费者，**死信队列 + 告警**比现在的“日志里翻异常”可靠得多；配合已有的 `SecurityAudit`/告警通道，可以做“死信突增”告警。

### 2.5 消息轨迹与检索：排障从“翻日志”变成“查消息”

- RabbitMQ：排查一条消息是否投递、被谁消费，基本靠管理插件 + 日志。
- RocketMQ：按 `msgId`/业务 key 查询消息、查看投递轨迹（生产→存储→消费）、消费进度；5.x 还有 Dashboard。
- 对本项目：`pay.success` 没到、券没发、订单没关，这类问题现在要跨服务查日志；有轨迹后定位时间从小时级降到分钟级。

### 2.6 堆积能力与吞吐：大促/活动场景更稳

- RabbitMQ：消息堆积在内存/磁盘，堆积量大时性能下降明显，镜像队列还有同步开销。
- RocketMQ：CommitLog 顺序写 + ConsumeQueue 索引，**百万级堆积对写入几乎无影响**；主从同步/ DLedger 选主比 RabbitMQ 镜像队列简单。
- 对本项目：发券、秒杀类活动（promotion）和支付回调洪峰是典型堆积场景；现在 RabbitMQ 单机 + 镜像队列，堆积 10 万级就要扩容。

### 2.7 过滤与订阅：少投无用的消息

- RocketMQ 支持 Tag 过滤、SQL92 属性过滤；RabbitMQ 靠 routing key + exchange 也能做，但主题一多就难维护。
- 对本项目：`pay.success` / `pay.refund.success` 可以同 topic 不同 tag，消费方按 tag 订阅，减少“收到再判断类型”的代码。

### 2.8 与现有技术栈的契合

- 项目已经用 Spring Cloud Alibaba（SCA 2025.1.0.0），SCA 自带 `spring-cloud-starter-stream-rocketmq`，Spring Cloud Stream 的 binder 抽象可以**不改业务代码**切换 binder（outbox 的 `OutboxPublisher` 已经是接口，只需换实现）。
- RocketMQ 5.x 官方支持 Kubernetes（NameServer/Broker/Proxy），与本项目 kind/k8s 部署方式一致。

## 3. 换与不换：分场景结论

| 场景 | 建议 | 理由 |
|:--|:--|:--|
| 支付/退款/订单状态事件 | **换** | 顺序 + 事务消息 + 死信，收益最大 |
| 优惠券发放/核销 | **换** | 顺序（同一用户券）+ 堆积能力 |
| 订单超时关单 | **换延迟消息** | 去掉扫表，精度更高 |
| 审计事件（Redis Stream） | **不换** | 轻量、量小、允许丢；上 MQ 反而增加运维面 |
| 搜索同步（canal→ES） | **不换** | 与 MQ 解耦，canal 更合适 |
| 定时批处理（PowerJob） | **不换** | RocketMQ 不是调度系统 |

## 4. 成本与风险

1. **迁移工作量**：换 binder + 消息模型（topic/tag/key）+ 事务消息改造 + 双跑对账，按本项目规模约 1–2 周（不含压测）。
2. **运维成本**：NameServer + Broker + Proxy 三个角色，比 RabbitMQ 单容器复杂；需要规划磁盘（CommitLog 默认 1G 文件、保留 72 小时）和监控。
3. **语义差异**：RocketMQ 的“至少一次”语义和 RabbitMQ 一样，消费端幂等不能省；事务消息的回查接口要幂等且能处理“本地事务未知”。
4. **团队熟悉度**：RabbitMQ 的 exchange/queue 模型和 RocketMQ 的 topic/queue 模型不同，排障思路要换。
5. **回滚**：建议双写/双订阅过渡，保留 outbox，以便失败时还能重发，确认消费对账无差异后再下线 RabbitMQ。

## 5. 渐进路线（如果要做）

1. **P0**：新增事件直接走 RocketMQ（promotion 发券、pay 回调），outbox 的 `OutboxPublisher` 增加 RocketMQ 实现，Rabbit 实现保留。
2. **P1**：订单超时改成延迟消息，停掉对应扫表任务；保留状态机幂等。
3. **P2**：pay/trade 的 outbox relay 换成事务消息（半消息 + 回查），`processed_event` 保留。
4. **P3**：全量切换 + 双跑对账 1–2 周，下线 RabbitMQ 与 Rabbit binder 依赖。

## 6. 一句话总结

**RocketMQ 对这个项目的价值不是“换个更快的 MQ”，而是把现在散落在 outbox 扫表、定时任务、手写重试里的问题，收回到 MQ 的标准能力里**：顺序、延迟、事务、死信、轨迹。审计和搜索同步不需要动；真正的迁移成本在事务消息改造和运维，收益在支付/订单/发券这三条主链路。
