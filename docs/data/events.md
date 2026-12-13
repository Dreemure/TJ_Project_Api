# MQ 事件目录（RabbitMQ / Spring Cloud Stream）

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：订单、支付、退款、课程域事件的 routing key、载荷、生产者和消费方。

> 以 `docker/nacos/*.yaml` 的 `spring.cloud.stream.bindings` 与各服务的
> `@Bean Consumer<...>` 为准。交换机都是 topic；未标注“outbox”的事件仍是
> 业务代码里直发（`StreamMqHelper.send`），见文末「已知缺口」。
>
> 绑定命名：`<语义>-out-0` / `<语义>-in-0`；一个绑定只对应一个 routing key。
>
> ⚠️ 消费者要生效，服务 yaml 必须**同时**写 `spring.cloud.function.definition`
> 与 `spring.cloud.stream.function.definition`（两处函数名一致）。只写后者时
> SCSt 5.x 不会创建绑定：队列不存在、消息进交换机后无人消费，且启动日志只有
> 一条 "Multiple functional beans were found" 的 WARN，不报错。

## 1. 业务事件

| 事件（routing key） | 交换机 | 生产方（绑定） | 消费方（绑定 / group） | 幂等 / 备注 |
|:--|:--|:--|:--|:--|
| `pay.success` | `pay.topic` | tj-pay `paySuccess-out-0`（outbox） | tj-trade `listenPaySuccess-in-0` / `trade.pay.success` | trade 按订单状态幂等；header `outboxEventId` 再兜一层 |
| `refund.status.change` | `pay.topic` | tj-pay `refundChange-out-0`（outbox，事件类型 `pay.refund.success`） | tj-trade `listenRefundResult-in-0` / `trade.refund.result` | 按退款单状态幂等 |
| `order.pay` | `order.topic` | tj-trade `orderPay-out-0`（outbox） | tj-learning `listenLessonPay-in-0` / `learning.lesson.pay`；tj-search `listenOrderPay-in-0` / `search.order.pay` | learning 用 `processed_event` + `uk_user_course` 幂等 |
| `order.refund` | `order.topic` | tj-trade `orderRefund-out-0`（outbox） | tj-learning `listenLessonRefund-in-0` / `learning.lesson.refund`；tj-search `listenOrderRefund-in-0` / `search.order.refund` | learning 靠退课删除幂等（未接 `processed_event`），search 靠文档覆盖 |
| `coupon.receive` | `promotion.topic` | tj-promotion `couponReceive-out-0`（outbox） | tj-promotion `listenCouponReceive-in-0` / `promotion-service-group`（自消费） | `uk_user_coupon_user_coupon` + `processed_event`；重复视为已发 |
| `course.up` | `course.topic` | tj-course `courseUp-out-0`（直发） | tj-search `listenCourseUp-in-0` / `search.course.up` | ES upsert |
| `course.down` | `course.topic` | tj-course `courseDown-out-0`（直发） | tj-search `listenCourseDown-in-0` / `search.course.down` | ES 下架 |
| `course.expire` | `course.topic` | tj-course `courseExpire-out-0`（直发） | tj-search `listenCourseExpire-in-0` / `search.course.expire` | ES 过期 |
| `course.delete` | `course.topic` | tj-course `courseDelete-out-0`（直发） | tj-search `listenCourseDelete-in-0` / `search.course.delete` | ES 删除文档，避免已删课程残留 |
| `reply.new` | `learning.topic` | tj-learning `writeReply-out-0`（直发） | tj-learning `listenWriteReplyMessage-in-0` / `points.reply` | 积分 |
| `sign.in` | `learning.topic` | tj-learning `signIn-out-0`（直发） | tj-learning `listenSignInMessage-in-0` / `points.sign-in` | 积分 |
| `section.learned` | `learning.topic` | tj-learning `learnSection-out-0`（直发） | tj-learning `listenLearnSectionMessage-in-0` / `points.section` | 积分 |
| `note.new` | `learning.topic` | tj-learning `writeNote-out-0`（直发） | tj-learning `listenWriteNodeMessage-in-0` / `points.note` | 积分 |
| `note.gathered` | `learning.topic` | tj-learning `noteGathered-out-0`（直发） | tj-learning `listenNodeGatheredMessage-in-0` / `points.note-gathered` | 积分 |
| `QA.times.changed` | `like.record.topic` | tj-remark `likeRecord-out-0`（直发） | tj-learning `listenReplyLikedTimesChange-in-0` / `qa.liked.times` | 点赞数同步 |
| `sms.message` | `sms.direct` | `sms-out-0`（直发，消息服务内部） | tj-message `listenSmsMessage-in-0` / `sms.message` | 短信发送 |
| `delay.order.query` | `trade.delay.topic` | tj-trade `orderDelay-out-0`（延迟队列） | tj-trade `listenOrderDelayQuery-in-0` / `delay.query` | 订单超时查询；延迟插件 |


## 2. outbox 事件（事务性投递）

业务事务内写 `outbox_event`，relay 用 `StreamBridge` 按 `tj.outbox.routes.<eventType>` 发到对应绑定。
**事件类型与 routing key 不一定相同**（如 `pay.refund.success` → `refund.status.change`）。

| eventType | 产出服务 | 绑定 | 交换机 / routing key | 消费方 |
|:--|:--|:--|:--|:--|
| `pay.success` | tj-pay | `paySuccess-out-0` | `pay.topic` / `pay.success` | tj-trade |
| `pay.refund.success` | tj-pay | `refundChange-out-0` | `pay.topic` / `refund.status.change` | tj-trade |
| `order.pay` | tj-trade | `orderPay-out-0` | `order.topic` / `order.pay` | learning、search |
| `trade.order.closed` | tj-trade | `orderClosed-out-0` | `order.topic` / `trade.order.closed` | **无** |
| `trade.order.timeout` | tj-trade | `orderTimeout-out-0` | `order.topic` / `trade.order.timeout` | **无** |
| `trade.pay.after_close` | tj-trade | `payAfterClose-out-0` | `order.topic` / `trade.pay.after_close` | **无** |
| `coupon.receive` | tj-promotion | `couponReceive-out-0` | `promotion.topic` / `coupon.receive` | tj-promotion（自消费） |

投递语义：**at-least-once**。relay 在发送后、标记前宕机或租约丢失会重投；
消费端用 header `outboxEventId` 做 `processed_event` 去重（trade 的
`pay.success`/`pay.refund.success`、learning 的 `order.pay`、promotion 的 `coupon.receive`），
其余消费靠业务状态/唯一键兜底。

## 3. 收口状态与剩余缺口

**已收口（2026-12-13）**

- `order.refund`：trade 由直发改为事务性 outbox（H1），与退款状态迁移同事务；learning 靠退课删除的业务幂等兜底，search 靠文档覆盖。
- `course.new` / `error.#`：常量与绑定已删除（N1），不再出现在事件表中。

**剩余**

- `trade.order.closed` / `trade.order.timeout` / `trade.pay.after_close`：已可投递，**没有消费方**；关闭流程已在 trade 内退券，事件是信息性的（F1，按业务需要再补）。
- learning 退款消费端已接 `processed_event`（`tryConsume("learning","order.refund",id)`，与退课删除同事务），见 [`outbox.md`](outbox.md) 的「消费端幂等」。
- 消费端 `processed_event` 默认保留 7 天、每天 04:20 清理，见 [`outbox.md`](outbox.md)。
