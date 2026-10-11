# 消息队列（MQ）说明

> 项目：`TJ_Project_Api`
> 技术栈：**纯 Spring Cloud Stream（SCSt）+ RabbitMQ**。生产与消费两侧都是 SCSt，**不引入任何 Spring AMQP 组件**
> （没有 `@RabbitListener`、没有 `RabbitTemplate`、没有 `spring-boot-starter-amqp`）。
> 本文说明"消息怎么发、怎么收、每条绑定现在到底通不通"。**排查 MQ 不生效的问题，先看第 3 节矩阵。**

---

## 1. 接线模型

| 角色   | 实现                                                       | 位置                                                                       |
| ------ | ---------------------------------------------------------- | -------------------------------------------------------------------------- |
| 生产者 | `StreamMqHelper`（自动装配的 Bean，字段一般叫 `mqHelper`） | `tj-common/.../Autoconfigure/Mq/StreamMqHelper.java`，Bean 见 `MqConfig`   |
| 消费者 | SCSt 函数式：`@Bean Consumer<T>`                           | 如 `LearningPointsConsumer`、`LessonChangeListener`、`SmsMessageProcessor` |

生产者调用只出现**绑定名**，`(交换机, routingKey)` 全在 Nacos 配置里：

```java
mqHelper.send(MqConstants.Binding.WRITE_NOTE_OUT, userId);
```

```yaml
# docker/nacos/learning-service.yaml
spring:
  cloud:
    stream:
      bindings:
        writeNote-out-0: { destination: learning.topic }
      rabbit:
        bindings:
          writeNote-out-0: { producer: { routing-key-expression: "'note.new'" } }
```

> 这就是新项目"send 方法去掉了 routingKey 参数"的原因：一个绑定名唯一确定一组
> (destination, routingKey)，从配置上排除了"交换机传对、key 传错"的可能。
> **不要试图把 routingKey 加回方法签名** —— `StreamBridge` 只认绑定名，硬塞进来的 key 只会进消息头，
> 而 binder 默认不读那个头。

---

## 2. 八条硬规则（都是本项目实际踩过的坑）

1. **绑定名必须在 yaml 里声明过。**
   `StreamBridge.send("没声明过的名字", ...)` 不会报错，它会**临时新建一个同名交换机**把消息发进去 ——
   没有队列绑定它，消息**静默丢失**。
   _（实例：`AsyncSmsClient` 曾写死 `"asyncSms-out-0"`，正确值是 `MqConstants.Binding.SMS_OUT`）_
   **推论：如果某条消息是由 client 库（如 `message-api` 的 `AsyncSmsClient`）代发，那么每个"依赖该库的服务"
   都要能找到这条绑定** —— 这类绑定统一声明在共享配置 `shared-rabbitmq.yaml` 里，而不是各服务各写一份。
   _（实例：`tj-user` 依赖 `message-api`，若 `sms-out-0` 只写在 message-service.yaml 里，
   tj-user 发短信时同样会静默丢失）_

2. **Rabbit binder 的专有属性必须写在 `spring.cloud.stream.rabbit.bindings.<绑定名>.<producer|consumer>.*` 下。**
   写在 `spring.cloud.stream.bindings.<绑定名>.producer.*` 这一层是**无效配置**（会被静默忽略），
   后果是 routingKey 退化成默认值（= destination 名），消费者按 key 绑定就永远收不到消息。
   核心命名空间只放 `destination` / `group` 这类通用属性。
   _（实例：全项目的 `routing-key-expression` 原先都写在核心命名空间，等于没生效）_

3. **输入绑定名 = `<函数名>-in-0`**，函数名就是 `@Bean` 的方法名。
   改方法名 → 必须同步改 `spring.cloud.function.definition`、`bindings`、`rabbit.bindings` 三处。

4. **多个消费者收同一交换机的不同 routingKey 时，`group` 必须各不相同。**
   队列名 = `destination.group`，共用一个 group 就是共用一条队列，消息会在多个处理器之间**轮询**，
   落到错误的处理器上。

5. **消费端必须用 `binding-routing-key` 收敛 key**（默认是 `#`，收全部）。
   不收敛的话，同一交换机上的每条队列都会收到**全部**消息 → 业务重复执行。
   _（实例：learning.topic 的 5 个积分消费者，不收敛会导致积分重复发放）_

6. **生产端与消费端声明的交换机类型必须一致。**
   SCSt 的 `exchangeType` 默认是 **topic**（生产/消费两侧都是）。
   如果某条绑定单独把一侧设成 `direct`，另一侧也必须设，否则后声明的一方会拿到
   `PRECONDITION_FAILED (inequivalent arg 'type')`。
   _（实例：`sms.direct` 两侧都显式声明 `exchange-type: direct`，因为交换机名就叫 direct）_

7. **消息体统一由 fastjson2 编解码。**
   SCSt 默认用 Jackson，本项目通过 `Fastjson2MessageConverter`（注册见 `MqConfig`）覆盖它 ——
   按 SCSt 官方机制，自定义 `MessageConverter` Bean 会被插到转换器栈的**最前面**，优先级高于内置实现。
   这样 MQ 与 HTTP 两层（`Fastjson2Config`）行为一致。
   一处**有意差异**：HTTP 层开了 `WriteLongAsString` 以规避前端 JS 精度问题，MQ 只在服务端之间流转，
   仍用 JSON number。

8. **区分两种"死信"概念。**
   `shared-rabbitmq.yaml` 的 `auto-bind-dlq` / `republish-to-dlq` 是 **binder 机制**：消费失败重试耗尽后进
   `<destination>.<group>.dlq`。它和业务自建的 `error.topic` **没有任何关系**，不要混为一谈。

---

## 3. 全量绑定现状矩阵

状态说明：✅ 已通 ｜ 🟡 两端代码就绪、等对端模块 ｜ 🔶 只发不收（设计如此）｜ ⛔ 断 ｜ 💀 死配置

| 绑定名                | destination         | routingKey             | 生产者                                                                 | 消费者                                                                          | 状态      |
| --------------------- | ------------------- | ---------------------- | ---------------------------------------------------------------------- | ------------------------------------------------------------------------------- | --------- |
| `courseNew-out-0`     | `course.topic`      | `course.new`           | **无**                                                                 | 无                                                                              | 💀 死配置 |
| `courseUp-out-0`      | `course.topic`      | `course.up`            | `CourseDraftServiceImpl`                                               | `listenCourseUp-in-0`（tj-search，见 4.5）                                      | ✅        |
| `courseDown-out-0`    | `course.topic`      | `course.down`          | `CourseDraftServiceImpl`                                               | `listenCourseDown-in-0`（tj-search，见 4.5）                                    | ✅        |
| `courseExpire-out-0`  | `course.topic`      | `course.expire`        | `CourseServiceImpl`                                                    | `listenCourseExpire-in-0`（tj-search，见 4.5）                                  | ✅        |
| `courseDelete-out-0`  | `course.topic`      | `course.delete`        | `CourseServiceImpl`                                                    | 无（tj-search 只订阅 up/down/expire，未订阅 delete，见 5.3）                    | 🔶        |
| `writeReply-out-0`    | `learning.topic`    | `reply.new`            | `InteractionReplyServiceImpl`                                          | `listenWriteReplyMessage-in-0`                                                  | ✅        |
| `signIn-out-0`        | `learning.topic`    | `sign.in`              | `SignRecordServiceImpl`                                                | `listenSignInMessage-in-0`                                                      | ✅        |
| `learnSection-out-0`  | `learning.topic`    | `section.learned`      | `LearningRecordServiceImpl`                                            | `listenLearnSectionMessage-in-0`                                                | ✅        |
| `writeNote-out-0`     | `learning.topic`    | `note.new`             | `NoteServiceImpl`                                                      | `listenWriteNodeMessage-in-0`                                                   | ✅        |
| `noteGathered-out-0`  | `learning.topic`    | `note.gathered`        | `NoteServiceImpl`                                                      | `listenNodeGatheredMessage-in-0`                                                | ✅        |
| `sms-out-0`           | `sms.direct`        | `sms.message`          | `AsyncSmsClient`                                                       | `listenSmsMessage-in-0`                                                         | ✅        |
| `orderPay-out-0`      | `order.topic`       | `order.pay`            | **无**（tj-trade 空壳）                                                | `listenLessonPay-in-0`（tj-learning）、`listenOrderPay-in-0`（tj-search）       | 🟡        |
| `orderRefund-out-0`   | `order.topic`       | `order.refund`         | **无**（tj-trade 空壳）                                                | `listenLessonRefund-in-0`（tj-learning）、`listenOrderRefund-in-0`（tj-search） | 🟡        |
| `likeRecord-out-0`    | `like.record.topic` | `QA.times.changed`     | `LikedRecordServiceRedisImpl`（由 PowerJob `LikedTimesCheckJob` 驱动） | `listenReplyLikedTimesChange-in-0`                                              | ✅        |
| `orderDelay-out-0`    | `trade.delay.topic` | `delay.order.query`    | **无**                                                                 | **无**                                                                          | ⛔        |
| `paySuccess-out-0`    | `pay.topic`         | `pay.success`          | **无**（tj-pay 空壳）                                                  | **无**                                                                          | ⛔        |
| `refundChange-out-0`  | `pay.topic`         | `refund.status.change` | **无**（tj-pay 空壳）                                                  | **无**                                                                          | ⛔        |
| `couponReceive-out-0` | `promotion.topic`   | `coupon.receive`       | **无**（tj-promotion 空壳）                                            | **无**                                                                          | ⛔        |
| `error-out-0`         | `error.topic`       | `error.#`              | **无**                                                                 | **无**（`error-in-0` 未声明）                                                   | ⛔ 零实现 |

绑定名常量统一定义在 `tj-common/.../Constants/MqConstants.java`。

> 矩阵每行是一个**出站绑定名**；消费者绑定名 = `<函数名>-in-0`（规则 3），
> 队列名 = `destination.group`。同一交换机上的多个消费者必须各用独立 group（规则 4），
> 具体 group 见 4.3 与 4.5。

> ⚠️ **时效性（2026-10-06 复核）**：矩阵"生产者"列是**纯 SCSt 改造完成时**的快照。
> 本轮 `tj-trade` / `tj-pay` / `tj-promotion` 也已实现并开始发消息（实测到的发送点）：
> `ORDER_PAY_OUT`（`OrderServiceImpl:245,502`）、`ORDER_REFUND_OUT`（`RefundApplyServiceImpl:529`）、
> `ORDER_DELAY_OUT`（`PayServiceImpl:150`）、`PAY_SUCCESS_OUT`（`PayOrderServiceImpl:325`、
> `NotifyServiceImpl:127,214`）、`REFUND_CHANGE_OUT`（`RefundOrderServiceImpl:313`、
> `NotifyServiceImpl:166`）、`COUPON_RECEIVE_OUT`（`UserCouponServiceImpl:104,156`），
> 对应绑定见 `docker/nacos/trade-service.yaml` / `pay-service.yaml` / `promotion-service.yaml`。
> 因此下表 `orderPay`/`orderRefund`/`orderDelay`/`paySuccess`/`refundChange`/`couponReceive`
> 六行的"生产者 = **无**"**已过时**，这几行与第 5、6 节的相关结论**以 yaml 与代码为准，待统一刷新**。

---

## 4. 已接通 / 已就绪的链路

### 4.1 learning.topic：自产自消，异步加积分（✅ 5 条）

`tj-learning` 既发也收：业务动作写库后发一条事件，消费端异步加积分，避免把积分结算塞进主流程。

| routingKey        | 生产者                                        | 积分类型 / 分值 | 每日上限 |
| ----------------- | --------------------------------------------- | --------------- | -------- |
| `reply.new`       | `InteractionReplyServiceImpl#saveReply`       | QA / 5          | 20       |
| `sign.in`         | `SignRecordServiceImpl`                       | SIGN / 消息自带 | 不限     |
| `section.learned` | `LearningRecordServiceImpl#addLearningRecord` | LEARNING / 10   | 50       |
| `note.new`        | `NoteServiceImpl#saveNote`                    | NOTE / 3        | 20       |
| `note.gathered`   | `NoteServiceImpl#gatherNote`                  | NOTE / 2        | 20       |

上限来自 `PointsRecordType`，即使消息重投也不会无限刷分。
5 个消费者各用独立 group，并用 `binding-routing-key` 收敛到各自的 key（规则 4、5）。

### 4.2 sms.direct：异步短信（✅）

`AsyncSmsClient#sendMessage` → `listenSmsMessage`（`SmsMessageProcessor`）。
两侧都显式声明 `exchange-type: direct`（规则 6）。

### 4.3 order.topic：消费端已就绪（两个服务各一套），等生产端（🟡）

同一个交换机上现在有 **4 个**消费者，分属两个服务、各自独立 group（规则 4）：

| 消费者绑定名              | 所在服务    | group                    | routingKey     | 语义                            |
| ------------------------- | ----------- | ------------------------ | -------------- | ------------------------------- |
| `listenLessonPay-in-0`    | tj-learning | `learning.lesson.pay`    | `order.pay`    | 把课程加进学员课表              |
| `listenLessonRefund-in-0` | tj-learning | `learning.lesson.refund` | `order.refund` | 从学员课表移除课程              |
| `listenOrderPay-in-0`     | tj-search   | `search.order.pay`       | `order.pay`    | 课程销量 +1（ES painless 自增） |
| `listenOrderRefund-in-0`  | tj-search   | `search.order.refund`    | `order.refund` | 课程销量 -1（ES）               |

4 个消费者都已改成 SCSt 函数并配好绑定，只等 `tj-trade` 把订单域实现出来（生产者目前为空）。
注意**不是只有 learning 在消费**：`order.pay`/`order.refund` 各有 learning 与 search 两个消费者，
所以两边的 group 必须不同，否则两个服务会抢同一条队列（规则 4）。

### 4.4 like.record.topic：点赞数回写回答（✅）

`remark-service` 的 `LikedRecordServiceRedisImpl#readLikedTimesAndSendMessage`（由 PowerJob 任务
`LikedTimesCheckJob` 触发）把 Redis ZSet 里的点赞数增量发到 `QA.times.changed`，
`listenReplyLikedTimesChange` 消费后批量写回 `interaction_reply.liked_times`。

> 老项目一次发两个 key（`QA.times.changed` 与 `NOTE.times.changed`）。新项目只发 QA：
> SCSt 的一个绑定名只能对应一个 routingKey，而 NOTE 既没有消费端、`Note` 也没有 `likedTimes` 字段，
> 把它塞进 QA 的 key 反而会污染 `interaction_reply`（详见 5.4）。

### 4.5 course.topic：tj-search 消费上架/下架/完结（✅ 3 条）

`tj-search` 已实现，把老项目的 `CourseEventListener`（原 3 个 `@RabbitListener`）改写成
SCSt 函数式消费者（`tj-search/.../Mq/CourseEventListener.java`），函数名与绑定名遵循规则 3，
绑定声明在 `docker/nacos/search-service.yaml`：

| 绑定名（= `<函数名>-in-0`） | destination    | group（队列名 = `destination.group`） | routingKey      | 语义                                   |
| --------------------------- | -------------- | ------------------------------------- | --------------- | -------------------------------------- |
| `listenCourseUp-in-0`       | `course.topic` | `search.course.up`                    | `course.up`     | gRPC 取 `CourseSearchDTO` 写入 ES 索引 |
| `listenCourseDown-in-0`     | `course.topic` | `search.course.down`                  | `course.down`   | 从 ES 索引删除该课程                   |
| `listenCourseExpire-in-0`   | `course.topic` | `search.course.expire`                | `course.expire` | 同下架（复用 `handleCourseDelete`）    |

3 个消费者各用独立 group（规则 4），且都用 `binding-routing-key` 收敛到自己的 key（规则 5）——
`course.topic` 上有 up/down/expire 三种消息，不收敛会让每条队列都收到全部三种。
`course.delete` 目前**没有**消费者（原因见 5.3），所以那一行仍是 🔶"只发不收"。

> 与 Canal 的分工见 5.3：Canal 负责 `course` 表的**行字段** upsert，
> MQ 负责"上架/下架/完结"的**语义动作**（上架要走 gRPC 补 `teacher` 等 Canal 拿不到的字段）。

---

## 5. 不通的链路与根因

### 5.1 根因一：业务模块空壳（不是"漏写一行 send"）

| 模块                           | 现状                                                                                                                                                                                                                                                                                         | 受影响的绑定                                 |
| ------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------- |
| `tj-trade`                     | 只有 `TradeApplication`                                                                                                                                                                                                                                                                      | `orderPay` / `orderRefund` / `orderDelay`    |
| `tj-pay`（api/domain/service） | 只有 3 个 `*Application`                                                                                                                                                                                                                                                                     | `paySuccess` / `refundChange`                |
| `tj-promotion`                 | 只有 `PromotionApplication`                                                                                                                                                                                                                                                                  | `couponReceive`                              |
| `tj-remark`                    | 已实现（实体/Mapper/Service/Controller/gRPC/PowerJob）                                                                                                                                                                                                                                       | `likeRecord` ✅                              |
| `tj-search`                    | 5 个消费者：`listenCourseUp`/`listenCourseDown`/`listenCourseExpire`（`course.topic`，key `course.up`/`course.down`/`course.expire`）、`listenOrderPay`/`listenOrderRefund`（`order.topic`，key `order.pay`/`order.refund`）；各自独立 group（`search.*`），绑定声明在 `search-service.yaml` | 课程上下架/过期与订单支付/退款后同步 ES 索引 |

> ⚠️ 上表 `tj-trade` / `tj-pay` / `tj-promotion` 三行同样是**改造完成时**的快照，本轮三者已实现、
> 生产者已经落地（精确发送点见 §3 矩阵下方的"时效性"说明）；`tj-remark` / `tj-search` 两行已按现状更新。

**改造完成时**的结论：这些模块的 pom 依赖、Nacos 绑定、数据库表、gRPC 契约全都齐了，
唯独业务代码为零 —— "线铺好了，电器没买"。对应的事件常量（`ORDER_*_OUT`、`PAY_SUCCESS_OUT`、
`COUPON_RECEIVE_OUT` …）在 Java 代码里引用次数都是 **0**。
（本轮这些常量已陆续被引用，是否仍为 0 请以 grep 结果为准。）

### 5.2 根因二：`error.topic` 异常收集是"零实现"

没有表、没有实体/Mapper/Service/DTO、没有消费端（连 `error-in-0` 都没在 yaml 声明）、没有上报点。
`MqConstants` 里 6 个 `ERROR_*` 常量引用数全部为 0；`CommonExceptionAdvice`（Servlet 侧全局异常处理）
与 `GatewayExceptionHandler`（网关侧）都只打日志 + 返回 `R.error`，不含任何 MQ 调用。

要接通至少需要同时补三处：**存储端**（`tj_message` 建错误表 + 实体/Mapper）、
**消费端**（`message-service.yaml` 加 `error-in-0` + `function.definition` + `@Bean Consumer`）、
**生产端**（两个异常处理器里上报）。

### 5.3 根因三：course.topic 只剩 `course.delete` 不能消费（up/down/expire 已接通）

- **`course.up/down/expire` 已有消费端（✅，详见 4.5）**：tj-search 的
  `listenCourseUp` / `listenCourseDown` / `listenCourseExpire` 负责上架写索引
  （经 gRPC 取 `CourseSearchDTO`）、下架与完结删索引。
  > 本文档早期版本写的是"索引同步走 Canal，**不需要 MQ 消费端**" —— 这个说法**已过时**，
  > 那是 tj-search 尚未实现时的判断。现在两个通道是**分工**，不是二选一。
- **Canal 与 MQ 的分工（两者并存）**：
  - **Canal**：`docker/docker-compose.yaml` 只监听 `tj_course\..*`，由
    `docker/canal-adapter/es7/course.yml` 把 `course` 表的**行字段** upsert 进 ES
    （`_index: course`、`_id: id`、`WHERE deleted = 0`）。它的 SQL **故意不含** `sold` / `teacher`：
    前者由订单事件自增、后者在 `course_teacher` 子表，都由应用侧维护（避免 Canal 用单表行数据覆盖）。
  - **MQ**：负责"上架 / 下架 / 完结"的**动作语义** —— 上架要把 `teacher` 等 Canal 拿不到的字段
    一起写进索引，下架/完结要把文档从索引里删掉。
  - 也就是说：**改名、改价、换分类**这类非上下架的行字段变化靠 Canal；
    **上下架/完结**靠 MQ。
- **学员权益不走课程事件**：学员的学习有效期由 `learning_lesson.expire_time` 决定
  （下单支付时按课程的 `validDuration` 写入），与"课程完结/下架"无关。
  因此 `course.expire`（课程完结）、`course.down`（下架）**不应当**让已购学员失效 ——
  这两个事件的消费者只动 ES 索引，不动学员课表，是设计如此。
- **`course.delete` 暂时也不能消费**：`CourseServiceImpl#delete` 目前只删了草稿表，
  **根本没有删除 course 表**（与 Controller 注释"先去删除……再去删除草稿"不符）。
  在它真正删除课程之前，给它加消费端会把"某课程所有学员的课表置为已失效"，
  而课程其实还在 —— 这是有害的。所以先修 `tj-course` 的删除，再谈消费端。
- **另有一个非 MQ 缺陷已在本次修复**：`isLessonValid` 原先只判断"课表行是否存在"，
  既不校验 `expireTime` 也不看 `status`，导致**课程过期后学员仍可播放**。
  现已补齐校验，并在过期时把状态落库为 `LessonStatus.EXPIRED`（详见第 6 节）。

### 5.4 根因四：`like.record.topic` 的 routingKey 两边不一致（✅ 已对齐）

- **原状**：`remark-service.yaml` 声明的 producer key 是 `NOTE.times.changed`；
  全项目唯一监听该交换机的消费者 `listenReplyLikedTimesChange` 绑定的 key 是 `QA.times.changed`
  （把点赞数写回 `InteractionReply.likedTimes`）。即 `NOTE.times.changed` 既无生产者也无消费者。
- **修复（2026-10，改的是生产者侧配置）**：`docker/nacos/remark-service.yaml` 的
  `likeRecord-out-0` producer key 改成 `'QA.times.changed'`。
  **为什么按消费方改而不是给 NOTE 加消费端**：① 消费端与落库字段（`interaction_reply.liked_times`）
  都已存在，改一行配置即可打通；② `Note` 实体**没有** `likedTimes` 字段，tj-learning 也没有对应的
  消费者/绑定，要补就得先定"笔记点赞数存哪张表"，属于业务决策，不该阻塞本服务上线。
- **生产者代码侧的连带约束**：SCSt 里一个绑定名唯一确定一组 (destination, routingKey)，
  代码不能按消息切换 key。因此 `LikedTimesCheckJob` 现在遍历 `LikeBizType.ALL`（= `["QA","NOTE"]`，
  见 SDK 的 `com.tjxt.tjmicroservice.Constants.LikeBizType`），**但两类都从同一个 `QA.times.changed`
  发出** —— 也就是 NOTE 的增量**借用了 QA 的 key**。消费端按 `interaction_reply.id` 匹配，
  笔记 id 匹配不到 → **0 行更新**（无害，但这段消息是空转的）。

- **★ 2026-10 更新：NOTE 的点赞数问题已经解决，且不需要给 `note` 加列**

  原先"恢复 NOTE 链路需要三件事"（给 note 加 `liked_times` 列 / 加消费端 / 加 producer 绑定）
  **已经作废**。因为 remark 侧新增了 gRPC `RemarkService.GetLikedTimes`：

  - 它的数据源是**点赞集合的基数**：`SCARD likes:set:biz:type:{bizType}:{bizId}` ——
    永久、精确、与"待通知增量队列"（`likes:times:type:*`，被 `ZPOPMIN` 取走即删）**完全无关**。
  - `tj-learning` 的 `NoteVO.likedTimes` 与 `ReplyVO.likedTimes` 都改为**直接查它**（`bizType=NOTE` / `QA`），
    因此：**不需要**给 `tj_learning.note` 加 `liked_times` 列，**不需要**给 NOTE 加消费端与 producer 绑定，
    MQ 回写那条链路对"前端显示点赞数"已经不再是必需。
  - `interaction_reply.liked_times` 列与 `listenReplyLikedTimesChange` 消费端**保留**（DB 里仍有这份冗余），
    但它不再是出参来源。

  **仍然存在的唯一缺口**：`LikedTimesCheckJob` 每轮仍会把 NOTE 的增量借 `QA.times.changed` 发出去，
  消费端匹配不到 → 空转。要彻底干净，需给 tj-remark 加一个独立的 producer 绑定
  （如 `likeRecordNote-out-0` → `NOTE.times.changed`）并在 `MqConstants.Binding` 加常量；
  或者干脆让 job 只遍历 `QA`（NOTE 已不依赖 MQ）。**这属于清理，不影响功能**。

- **注意**：`likes:times:type:*` 是"待通知队列"而不是"点赞数存储"（`ZPOPMIN` 取走即删），
  若定时任务长期不调度，该 ZSet 会持续增长（一个业务对象一条记录，增长很慢）。
  **查点赞数一律走 `GetLikedTimes`（SCARD），不要读这个 ZSet。**

---

## 6. 待办（按优先级）

| 优先级 | 事项                                | 说明                                                                                                                                                                                                                                |
| ------ | ----------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| P0     | 实现 `tj-trade` 订单域              | 消费端已就绪（tj-learning 的 `listenLessonPay/Refund` + tj-search 的 `listenOrderPay/Refund`，见 4.3）；本轮 tj-trade 的生产端也已落地（`OrderServiceImpl` / `RefundApplyServiceImpl` 已 `send`），待端到端联调核对                 |
| P1     | 异常收集落地                        | 见 5.2，三端全空，需先定表结构                                                                                                                                                                                                      |
| —      | ~~对齐 `like.record.topic` 的 key~~ | ✅ 本次已修：生产端 key 对齐到消费方的 `QA.times.changed`（改的是 `remark-service.yaml`）；NOTE 侧仍需业务决策（见 5.4）                                                                                                            |
| P2     | 修 `tj-course` 的课程删除           | 见 5.3：`delete` 没删 course 表；修完再给 `course.delete` 加消费端                                                                                                                                                                  |
| P2     | 清理死配置                          | `courseNew-out-0` 无人发送（`COURSE_NEW_OUT` 只在 `MqConstants` 里声明过）；6 个 `ERROR_*` 常量同样零引用（与 5.2 的"零实现"是同一件事）。~~`ORDER_*_OUT` / `PAY_*` / `COUPON_*`~~ 本轮已被各模块使用，见 §3 矩阵下方的"时效性"说明 |
| P2     | `tj-course` 缓存失效                | 全项目没有一个 `@CacheEvict`，上架/下架/完结/删除都不清缓存                                                                                                                                                                         |
| —      | ~~课表过期仍可播放~~                | ✅ 本次已修：`isLessonValid` 校验 `status` + `expireTime`，并懒更新为 `EXPIRED`                                                                                                                                                     |
| —      | ~~AMQP 混用~~                       | ✅ 本次已改纯 SCSt：4 个 `@RabbitListener` 全部改写成 `@Bean Consumer<T>`                                                                                                                                                           |

---

## 7. broker 清理：切换纯 Stream 后要删的 4 条孤儿队列

原来的 4 条 `@RabbitListener` 队列是**durable**的，改写成 SCSt 后新队列名变成
`<destination>.<group>`，**旧队列不会被自动删除，也不会再有人消费**；
但它们仍然绑定在同一个交换机上、key 也一样，因此**每个消息都会被复制一份进旧队列并无限堆积**
（典型的"消息泄漏 / 磁盘被悄悄吃满"）。

被清理对象（**只删这 4 条**，其余一律不动）：

| 旧队列（`@RabbitListener` 声明） | 现在由谁消费                         |
| -------------------------------- | ------------------------------------ |
| `sms.message.queue`              | `sms.direct.sms.message`             |
| `learning.lesson.pay.queue`      | `order.topic.learning.lesson.pay`    |
| `learning.lesson.refund.queue`   | `order.topic.learning.lesson.refund` |
| `qa.liked.times.queue`           | `like.record.topic.qa.liked.times`   |

> 注意：新队列因为 `shared-rabbitmq.yaml` 开了 `auto-bind-dlq`，声明时带了
> `x-dead-letter-exchange` 参数，与旧队列的参数不同 —— 所以**不能靠"复用同名队列"来平滑过渡**，
> 只能新建队列后删除旧的。

### 7.1 动手前：先把队列列全并逐条确认

**凭据**：`docker/docker-compose.yaml` 里是 `RABBITMQ_DEFAULT_USER: admin` /
`RABBITMQ_DEFAULT_PASS: admin123`，**不是 `guest/guest`**。而且 `guest` 默认只允许从 broker
本机 loopback 登录，从宿主机打 `127.0.0.1:15672` 会被直接拒（实测 401 `{"error":"not_authorized"}`）。

```powershell
# 方式一：管理 API（vhost 的 / 要 URL 编码成 %2F）
$h = @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("admin:admin123")) }
Invoke-RestMethod "http://127.0.0.1:15672/api/queues/%2F" -Headers $h |
    Sort-Object name | Format-Table name, durable, messages, consumers

# 方式二：容器内 rabbitmqctl（不走 HTTP，无认证问题）
docker exec TJ-rabbitmq rabbitmqctl list_queues -p / name durable messages consumers
```

**白名单 / 黑名单**（列出来的每一条都要过一遍）：

- ✅ 只允许删上表那 4 个名字；
- ❌ **任何以 `.dlq` 结尾的队列都不要删** —— 那是 binder 的失败消息兜底，删了会丢排障现场；
- ❌ 新架构在用的队列（形如 `<destination>.<group>`：`course.topic.search.course.up`、
  `order.topic.learning.lesson.pay`、`like.record.topic.qa.liked.times`、`sms.direct.sms.message` …）
  以及 `shared-rabbitmq.yaml` 里声明过的任何绑定对应的队列，都不要删。

### 7.2 删除（只删这 4 条）

```powershell
$names = @("sms.message.queue", "learning.lesson.pay.queue",
           "learning.lesson.refund.queue", "qa.liked.times.queue")
$h = @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("admin:admin123")) }
foreach ($n in $names) {
    Invoke-RestMethod -Method Delete -Uri "http://127.0.0.1:15672/api/queues/%2F/$n" -Headers $h
}
```

```powershell
# 等价写法（容器内；删之前确认该队列上没有消费者）
docker exec TJ-rabbitmq rabbitmqctl delete_queue sms.message.queue
```

### 7.3 验证与不删的后果

```powershell
docker exec TJ-rabbitmq rabbitmqctl list_queues -p / name    # 这 4 个名字应当消失
```

**不删的后果**：队列仍绑在原交换机的原 routingKey 上，每条匹配的消息都会被**多复制一份**进去；
没有消费者 → 消息无限堆积 → broker 磁盘被悄悄吃满，一旦低于 `disk_free_limit`
会触发**全 broker 阻塞发布**（所有服务的发送端一起挂住）。SCSt 不会自动回收它们：
新队列名是 `<destination>.<group>`，与旧名不同，不属于"同名复用"。

> **本次核对结论（2026-10-06，本机）**：`TJ-rabbitmq` **正在运行**
> （`rabbitmq:3.12-management-alpine`，5672/15672 均已映射），但管理 API 与 `rabbitmqctl`
> 都显示 **vhost `/` 下队列数 = 0**，且本次启动日志里也不含这 4 个名字 ——
> 这 4 条历史队列在当前 broker 里**已经不存在**（其数据卷
> `tj_project_TJ-rabbitmq-data` 创建于 2026-09-13，并非全新的卷）。
> 因此本次**没有执行任何删除**（无对象可删，也避免误删）。
> 若你的环境里能列出这 4 条队列，按 7.1 → 7.2 → 7.3 执行即可。

---

## 8. 新增一条 MQ 事件的 checklist

1. 在 `MqConstants.Binding` 加常量，命名 `<业务>-out-0`（与 yaml 的 key 一致）。
2. 在**生产者所在服务**的 yaml 里声明绑定，注意分成两层：
   ```yaml
   spring:
     cloud:
       stream:
         bindings:
           xxx-out-0: { destination: <交换机> } # 核心命名空间
         rabbit:
           bindings:
             xxx-out-0: # binder 专有属性写这里，否则无效
               producer:
                 routing-key-expression: "'<routingKey>'"
                 # 需要延迟投递时加 delayed-exchange: true，并确认 broker 装了延迟插件
   ```
3. 代码里 `mqHelper.send(MqConstants.Binding.XXX_OUT, payload)`，**不要写裸字符串**；需要延迟用 `sendDelayMessage`。
4. 消费端写成 SCSt 函数式：`@Bean Consumer<T>`，方法名记为 `<func>`。
   载荷尽量用**非泛型**类型（POJO / 数组 / 标量），避免依赖泛型推断。
5. 在**消费者所在服务**的 yaml 里补三处：
   ```yaml
   spring:
     cloud:
       stream:
         function:
           definition: '<func>' # 多个函数用 ; 分隔
         bindings:
           <func>-in-0: { destination: <交换机>, group: <本消费者专属> }
         rabbit:
           bindings:
             <func>-in-0: { consumer: { binding-routing-key: '<routingKey>' } }
   ```
6. 自测：RabbitMQ 控制台确认**队列已建、且 binding routing key 正确**；在 `Exchanges` 里确认
   交换机类型与预期一致；发一条再确认消费日志。
7. 若该交换机是 `direct` 类型，生产端与消费端都要显式写 `exchange-type: direct`（规则 6）。

---

## 9. 排查手册

| 现象                                   | 排查方向                                                                                                                                |
| -------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| 消息"发出去了但没人收到"               | 绑定名是否在 yaml 声明过（规则 1）；routingKey 是否写在了 rabbit 命名空间（规则 2）；消费端 `binding-routing-key` 与生产端 key 是否一致 |
| 业务被执行了多次                       | 消费端 group 是否与其他消费者重复（规则 4）；`binding-routing-key` 是否漏配导致收全量（规则 5）                                         |
| 启动/发送报 `PRECONDITION_FAILED`      | 交换机类型不一致（规则 6）；或队列属性（durable/DLX 参数）与既有队列不一致                                                              |
| 反序列化异常 / 收到的对象字段全是 null | 消息体转换器（规则 7）；泛型载荷的目标类型推断                                                                                          |
| 消费失败的消息去哪了                   | `<destination>.<group>.dlq`（binder 自动 DLQ）；与 `error.topic` 无关（规则 8）                                                         |
| 改了消费方法名后不生效                 | 绑定名跟着方法名变了：`function.definition` + `bindings` + `rabbit.bindings` 三处都要改（规则 3）                                       |
| 磁盘被 MQ 占满                         | 是否有"没人消费但仍在绑定中"的历史队列（第 7 节）                                                                                       |
