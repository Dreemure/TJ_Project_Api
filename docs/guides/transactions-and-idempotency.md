# 事务、回滚与幂等：什么业务才需要考虑

> **状态**：现行
> **最后核对**：2026-12-18
> **适用**：写新的写接口、MQ 消费者、定时任务或跨服务调用前，用来自查「要不要事务 / 要不要手动事务 / 要不要幂等 / 怎么兜底」。模型分层见 [layering-and-models.md](layering-and-models.md)；outbox 细节见 [../data/outbox.md](../data/outbox.md)；跨库事务见 [../data/seata.md](../data/seata.md)。

## 0. 一分钟判断

```text
这次动作改了几处「必须同生共死」的状态？
├─ 只有 1 处（单表单条 SQL）/ 纯读 ────── 不需要事务
└─ ≥ 2 处（多表、状态+流水、DB+事件）── 需要本地事务 @Transactional（默认，失败回滚）
     ├─ 事务方法会被同类自调用 / 在 MQ lambda 里 ── 改 TransactionTemplate（手动事务）
     ├─ 跨服务、必须一起成败、链路短 ────────────── Seata @GlobalTransactional（只有 2 条链路）
     └─ 跨服务但能接受短暂不一致 ────────────────── 本地事务 + outbox + 幂等消费 + 补偿

这个动作可能被执行两次吗？（MQ 至少一次、支付回调重发、重复提交、定时重跑、重试）
├─ 会 ── 需要幂等：唯一约束 / processed_event / 状态机条件更新 / 业务唯一键兜底
└─ 不会、纯读、天然幂等 ── 不需要额外处理
```

一句话：**改多处要事务，会被重复就要幂等；跨服务默认最终一致（outbox），不是默认 Seata。**

## 1. 什么时候需要事务与回滚

| 场景 | 本项目实例 | 为什么 |
| --- | --- | --- |
| 多表写入 | `OrderServiceImpl.placeOrder`（:120）写 `order` + `order_detail`，并发优惠券核销 | 订单和明细必须同时存在，否则是残缺订单 |
| 状态迁移 + 流水/事件 | 取消/超时关单：改状态 + 写 outbox（`OrderServiceImpl:413`）；支付成功 `handlePaySuccess`（:549）更新订单/明细 + outbox | 状态变了事件没写（或反过来）就对不上账 |
| 条件更新 + 成功事件 | `PayOrderServiceImpl.updatePayStatus2DB`（:433）：条件更新支付单 + 成功事件在同一个 `transactionTemplate.execute` 里 | 不能出现「支付单成功但事件丢了」 |
| 扣减 / 占用类 | 领券、核销（`issue_num`）、名额类更新 | 带条件 UPDATE + 唯一键，防超发也防重复 |
| 写库和「发事件」要一致 | `outboxWriter.append(...)` 与业务写在同一个事务（`OutboxWriter.append` 就是一条 insert，`OutboxWriter.java:25`） | 回滚则事件一起回滚；提交后 `OutboxRelay` 才投递。**不要直接发 MQ** |
| 跨服务强一致 | `OrderServiceImpl.placeOrder`（:118）的 `@GlobalTransactional`：trade 下单 + promotion 核销；`CourseDraftServiceImpl.upShelf`（:363）：course 上架 + exam 题库 | 两个库必须一起成败，见 [../data/seata.md](../data/seata.md) |
| 跨服务但可最终一致 | 已关闭订单收到支付成功：不抛错、不「回滚」，写补偿事件 `trade.pay.after_close`（`OrderServiceImpl:587`） | 钱已到账回滚不了，只能记录等人工/对账处理 |

### 不需要事务的情况

- 单条 insert / update（没有其他副作用）——自动提交即可，不必给 Service 每个方法都挂 `@Transactional`。
- 纯读查询。
- 日志、审计、可丢的通知类副作用。
- 已经由数据库唯一约束保证的重复（把 `DuplicateKeyException` 当作「已处理」）。

### 回滚规则（Spring 的默认值别记错）

- `@Transactional` **默认只在 `RuntimeException` / `Error` 时回滚**，受检异常不回滚。项目在 29 处显式写了 `rollbackFor = Exception.class`（如 `OrderServiceImpl:118-119`、`CourseDraftServiceImpl:363-364`）。写自己的事务时照抄 `rollbackFor = Exception.class`。
- 回滚的是**本事务的数据源（数据库）**。下面这些**不回滚**：已经发出的 MQ、Redis、ES、本地缓存、已经调用的远程服务（除非 Seata 全局事务）。所以：
  - 通知类副作用放事务提交之后；
  - 需要「写库成功才发事件」的，用 outbox 同事务；
  - 已经发生但业务冲突的，写补偿事件 / 对账。

### 高频坑（项目里真实遇到过的）

1. **自调用**：同类内直接调用自己的 `@Transactional` 方法不经过 Spring 代理，事务不生效。`PayOrderServiceImpl.updatePayStatus2DB` 是 private 且被同类调用，注释写明「`@Transactional` 不生效」→ 改用 `TransactionTemplate`（`PayOrderServiceImpl:428-433`）。
2. **MQ 监听 lambda 里**：`@Transactional` 标在 `Consumer` 的 lambda 上不起作用。项目把「`tryConsume` 去重登记 + 业务落库」一起包进 `new TransactionTemplate(transactionManager).execute(...)`：`LessonChangeListener:63/81-88`、`PromotionMqHandler:77-85`、`PayMessageListener:74-80`。否则会出现「业务回滚了，但 processed_event 已提交」→ 重投被误判为已消费，消息丢了。
3. **事务里做远程调用 / 长耗时**：渠道 HTTP 查询放模板外，只把结果落库那一下放进事务（`PayOrderServiceImpl:432` 的注释）。Seata 的跨服务调用是例外，也只用在两条链路且设了 60s 超时。
4. **事务里直接发 MQ**：发送成功但数据库回滚 → 下游收到不存在的业务。已统一改 outbox（见 [../data/outbox.md](../data/outbox.md)）。
5. **传播行为**：默认 `REQUIRED`（加入已有事务）；`REQUIRES_NEW` 会独立提交，外层回滚带不走它，慎用。

## 2. 手动事务（TransactionTemplate）什么时候开

加 `@Transactional` 是默认选择。只有两种情形才用编程式事务（注入 / `new TransactionTemplate(transactionManager)`）：

1. **必须先做事务外的事，再做一段短事务**：`PayOrderServiceImpl` 先调渠道查询（HTTP），再在 `transactionTemplate.execute` 里做条件更新 + 写 outbox（`:428-454`）；`checkPayOrder` 定时对账也是逐笔短事务提交。
2. **Spring 代理切不到的地方**：同类私有方法 / 自调用、MQ 的 `Consumer` lambda 里要串「幂等登记 + 业务」。例子：`LessonChangeListener`、`PromotionMqHandler`、`PayMessageListener`。

规则：

- 模板里只放**数据库操作 + outbox append**；不要包 `try/catch` 吞异常（要抛出去才会回滚）。
- `execute` 的返回值可能是 `null`，用 `Boolean.TRUE.equals(...)` 判断（`PayOrderServiceImpl:449` 就是这种写法）。
- 只读或单条 SQL 不要为「细粒度」而手动开事务。

## 3. 跨服务一致性：Seata 还是 outbox

| 选择 | 何时用 | 项目实例 |
| --- | --- | --- |
| Seata AT `@GlobalTransactional` | 两个服务 / 两个库必须同时成功或失败，链路短，能接受回滚成本 | `OrderServiceImpl.placeOrder:118`（下单 + 优惠券核销）、`CourseDraftServiceImpl.upShelf:363`（上架 + 题库发布） |
| 本地事务 + outbox + 幂等消费 | 允许短暂不一致，最终一致（默认选这个） | 支付成功 → 加课 / 发券 / 订单状态；退款 → 退课 / 退优惠券 |
| 补偿事件 + 对账 / 人工 | 冲突已发生、回滚不了 | `trade.pay.after_close`（`OrderServiceImpl:587`） |

判据：调用链长、外部支付不可回滚、下游可重放 → **outbox**；两个内部服务要一起撤、失败少 → **Seata**。项目只有 2 处 `@GlobalTransactional`，不要扩散。

## 4. 幂等：什么时候必须有，靠什么防

### 哪些场景必须有

- **MQ 消费者**：outbox 是 at-least-once（relay 重试、租约过期换实例、手动回放都会重复投递）→ 所有消费者都要幂等。
- **第三方 / 支付回调**：支付宝会重复通知；订单状态、`notify_status` 必须判重。
- **用户重复提交**：重复点「提交订单」「立即购买」。
- **定时任务 / 对账**：`checkPayOrder` 每轮可能再次扫到同一笔。
- **重试**：HTTP / gRPC 重试、网关重试。

不需要：只读查询；天然幂等（按主键 delete、`SET 固定值`）；无副作用。

> **已补上（2026-12-18）**：下单接口 `POST /trade/v2/orders/placeOrder` 增加了客户端幂等键 `requestId`（`PlaceOrderDTO.requestId`，≤ 64 字符）：`tj_trade.order` 新列 `request_id` + 唯一索引 `uk_order_user_request(user_id, request_id)`（NULL 可重复），旧客户端不传时退回按预下单 `orderId` 主键幂等。先查后返；并发撞唯一键 → 捕获 `DuplicateKeyException` → `selectByRequestIdForUpdate` 当前读回先到的那一单；他人订单号按「订单不存在」拒绝。前端 Protal 在 `utils/order-request-id.ts` 按「排序后的课程 id」在 sessionStorage 固定请求号，成功才清。领券 / 兑换仍由 `(user_id, coupon_id)` 唯一键兜底。

### 四件武器（从最可靠开始）

1. **唯一约束（最后防线）**：`processed_event` 主键（去重登记表）、`user_coupon(user_id, coupon_id)`（`uk_user_coupon_user_coupon`）、`user_course(user_id, course_id)`（`uk_user_course`）、`pay_order(pay_order_no)` 等，见 `db/schema.sql`。
2. **去重表 + `IdempotentConsumer.tryConsume`**：以 MQ 消息头 `outboxEventId` 为键，按「service / eventType / eventId」登记（`IdempotentConsumer.java:52-57`）。第一次插入成功 → 继续；`DuplicateKeyException` → 已处理，返回 false（`:27-39`）。**必须与业务同事务**（见 §1 坑 2）。
3. **状态机 / 条件更新（CAS）**：`UPDATE ... SET status=新 WHERE id=? AND status=旧`，看影响行数，0 行就是别人做过。例：`PayOrderServiceImpl.updateCurrentPayAttempt`；`handlePaySuccess` 对已支付订单直接返回、不重发事件（`OrderServiceImpl:580-583`）。
4. **业务唯一键兜底**：没有 `outboxEventId` 的手工回放只 WARN 一次然后照常处理，靠唯一键 / `DuplicateKeyException` 视为「已发放」（`PromotionMqHandler:72-75` 的注释、`UserCouponServiceImpl` 的 DuplicateKey 处理）。

### 本项目的幂等清单

| 场景 | 幂等键 | 手段 | 代码 |
| --- | --- | --- | --- |
| 支付成功 → 订单已支付 | `outboxEventId` | `processed_event`（trade / pay.success）+ 状态判重 | `PayMessageListener:74-80`、`OrderServiceImpl.handlePaySuccess:549` |
| 支付成功 → 加课 | `outboxEventId` | `tryConsume("learning","order.pay",id)` + `user_course` 唯一键 | `LessonChangeListener:81-88` |
| 领券 | `outboxEventId` + `(user_id, coupon_id)` | `tryConsume("promotion","coupon.receive",id)` + 唯一键 + DuplicateKey 视为已发 | `PromotionMqHandler:77-85` |
| 下单（HTTP 写接口） | 客户端 `requestId`（+ 预下单 `orderId`） | `order.request_id` 唯一索引 `uk_order_user_request`；同请求号重试返回原单不写库；撞键回读先到的那一单 | `OrderServiceImpl.placeOrder`、`OrderMapper.selectByRequestId` |
| 退款 → 退课 | `outboxEventId` | `tryConsume("learning","order.refund",id)` | `LessonChangeListener` 的退款消费者 |
| 支付 / 退款对账 | 支付单状态 | `updateCurrentPayAttempt` 条件更新；成功才 append outbox | `PayOrderServiceImpl:433-447` |

> `processed_event` 默认只保留 7 天（每天 04:20 清理，`ProcessedEventCleaner`）；更早的重复投递只剩业务唯一键兜底。见 [../data/outbox.md](../data/outbox.md)。

### 锁与重试（别把锁当幂等）

- `OutboxRelay` 用 Redis 租约 `outbox:relay:lock`（`setIfAbsent` + token，30s）避免多实例同时跑；**租约过期没有 fencing**，旧实例可能还在投 → 仍会重复投递 → 消费端必须幂等。
- 领券等用 Redis Lua 做预校验，最终以数据库唯一键为准。
- 失败重试：`OutboxRelay` 退避 10s → 1m → 5m → 30m → 30m，第 6 次失败进 `outbox_dead_letter` 并置 `status=2`（`OutboxRelay.java:36-45`、`:145-148`）。业务事务已经提交，事件不会因为 MQ 抖动而丢；**重试本身就是重复投递**。

## 5. 写新功能前的 6 个问题

1. 这个动作写了几处？只有一张表单行 → 不用事务；≥ 2 处 → `@Transactional` + `rollbackFor`。
2. 有没有写库之外的副作用（MQ / 缓存 / ES / 远程）？能进同一事务的只有 DB 与 outbox；其余放提交之后，或补偿。
3. 跨服务吗？必须同生共死且不可补偿 → Seata；否则 → outbox + 幂等消费（默认）。
4. 可能被重复执行吗（消息重投 / 回调重发 / 双击 / 重跑 / 重试）？→ 选幂等键：外部消息用 `outboxEventId`，用户请求用请求号，业务唯一键兜底。
5. 事务方法会被同类自调用、或放进 lambda 吗？→ 是就改 `TransactionTemplate`。
6. 事务里有没有 HTTP / gRPC / 长耗时？→ 移到事务外；Seata 链路要短并设超时。

## 6. 现状数字（2026-12-18，`tj-*` 主代码）

| 项 | 数量 | 分布 |
| --- | --- | --- |
| `@Transactional` | 109 | course 42、trade 13、pay 11、learning 9、user 8、auth 7、promotion 6、exam 5、message 4、common 2、media 2 |
| 显式 `rollbackFor` | 29 | 多为跨库 / 多表写的方法 |
| `TransactionTemplate` | 31（含测试） | 主代码：pay 对账、trade / pay / learning / promotion 的 MQ 监听 |
| `@GlobalTransactional` | 2 | `OrderServiceImpl.placeOrder:118`、`CourseDraftServiceImpl.upShelf:363` |
| `tryConsume(...)` | 3 个监听类 | `PayMessageListener`、`LessonChangeListener`（加课 + 退课）、`PromotionMqHandler` |
| `outboxWriter.append(...)` | 12 处引用，9 处生效 | trade 4、pay 2、promotion 2（另有 3 处已被注释的旧代码） |

## 7. 相关文档

- [layering-and-models.md](layering-and-models.md)：PO / DAO / BO / DTO / VO 在本项目的落点
- [../data/outbox.md](../data/outbox.md)：outbox 结构、relay、重试、死信、消费端幂等
- [../data/seata.md](../data/seata.md)：Seata AT 接入、可用链路与验收
- [../data/mq.md](../data/mq.md)：MQ 拓扑、绑定、重试与死信
- [../data/database.md](../data/database.md)：库表、唯一键与迁移纪律
- [functional-programming.md](functional-programming.md)：纯函数边界（规则抽到哪里）
