# 消息队列（MQ）说明

> 项目：`TJ_Project_Api`
> 技术栈：**纯 Spring Cloud Stream（SCSt）+ RabbitMQ**。生产与消费两侧都是 SCSt，**不引入任何 Spring AMQP 组件**
> （没有 `@RabbitListener`、没有 `RabbitTemplate`、没有 `spring-boot-starter-amqp`）。
> 本文说明"消息怎么发、怎么收、每条绑定现在到底通不通"。**排查 MQ 不生效的问题，先看第 3 节矩阵。**

---

## 1. 接线模型

| 角色 | 实现 | 位置 |
|---|---|---|
| 生产者 | `StreamMqHelper`（自动装配的 Bean，字段一般叫 `mqHelper`） | `tj-common/.../Autoconfigure/Mq/StreamMqHelper.java`，Bean 见 `MqConfig` |
| 消费者 | SCSt 函数式：`@Bean Consumer<T>` | 如 `LearningPointsConsumer`、`LessonChangeListener`、`SmsMessageProcessor` |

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
   *（实例：`AsyncSmsClient` 曾写死 `"asyncSms-out-0"`，正确值是 `MqConstants.Binding.SMS_OUT`）*
   **推论：如果某条消息是由 client 库（如 `message-api` 的 `AsyncSmsClient`）代发，那么每个"依赖该库的服务"
   都要能找到这条绑定** —— 这类绑定统一声明在共享配置 `shared-rabbitmq.yaml` 里，而不是各服务各写一份。
   *（实例：`tj-user` 依赖 `message-api`，若 `sms-out-0` 只写在 message-service.yaml 里，
   tj-user 发短信时同样会静默丢失）*

2. **Rabbit binder 的专有属性必须写在 `spring.cloud.stream.rabbit.bindings.<绑定名>.<producer|consumer>.*` 下。**
   写在 `spring.cloud.stream.bindings.<绑定名>.producer.*` 这一层是**无效配置**（会被静默忽略），
   后果是 routingKey 退化成默认值（= destination 名），消费者按 key 绑定就永远收不到消息。
   核心命名空间只放 `destination` / `group` 这类通用属性。
   *（实例：全项目的 `routing-key-expression` 原先都写在核心命名空间，等于没生效）*

3. **输入绑定名 = `<函数名>-in-0`**，函数名就是 `@Bean` 的方法名。
   改方法名 → 必须同步改 `spring.cloud.function.definition`、`bindings`、`rabbit.bindings` 三处。

4. **多个消费者收同一交换机的不同 routingKey 时，`group` 必须各不相同。**
   队列名 = `destination.group`，共用一个 group 就是共用一条队列，消息会在多个处理器之间**轮询**，
   落到错误的处理器上。

5. **消费端必须用 `binding-routing-key` 收敛 key**（默认是 `#`，收全部）。
   不收敛的话，同一交换机上的每条队列都会收到**全部**消息 → 业务重复执行。
   *（实例：learning.topic 的 5 个积分消费者，不收敛会导致积分重复发放）*

6. **生产端与消费端声明的交换机类型必须一致。**
   SCSt 的 `exchangeType` 默认是 **topic**（生产/消费两侧都是）。
   如果某条绑定单独把一侧设成 `direct`，另一侧也必须设，否则后声明的一方会拿到
   `PRECONDITION_FAILED (inequivalent arg 'type')`。
   *（实例：`sms.direct` 两侧都显式声明 `exchange-type: direct`，因为交换机名就叫 direct）*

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

| 绑定名 | destination | routingKey | 生产者 | 消费者 | 状态 |
|---|---|---|---|---|---|
| `courseNew-out-0` | `course.topic` | `course.new` | **无** | 无 | 💀 死配置 |
| `courseUp-out-0` | `course.topic` | `course.up` | `CourseDraftServiceImpl` | 无（索引走 Canal） | 🔶 |
| `courseDown-out-0` | `course.topic` | `course.down` | `CourseDraftServiceImpl` | 无（见 5.3） | 🔶 |
| `courseExpire-out-0` | `course.topic` | `course.expire` | `CourseServiceImpl` | 无（见 5.3） | 🔶 |
| `courseDelete-out-0` | `course.topic` | `course.delete` | `CourseServiceImpl` | 无（见 5.3） | 🔶 |
| `writeReply-out-0` | `learning.topic` | `reply.new` | `InteractionReplyServiceImpl` | `listenWriteReplyMessage-in-0` | ✅ |
| `signIn-out-0` | `learning.topic` | `sign.in` | `SignRecordServiceImpl` | `listenSignInMessage-in-0` | ✅ |
| `learnSection-out-0` | `learning.topic` | `section.learned` | `LearningRecordServiceImpl` | `listenLearnSectionMessage-in-0` | ✅ |
| `writeNote-out-0` | `learning.topic` | `note.new` | `NoteServiceImpl` | `listenWriteNodeMessage-in-0` | ✅ |
| `noteGathered-out-0` | `learning.topic` | `note.gathered` | `NoteServiceImpl` | `listenNodeGatheredMessage-in-0` | ✅ |
| `sms-out-0` | `sms.direct` | `sms.message` | `AsyncSmsClient` | `listenSmsMessage-in-0` | ✅ |
| `orderPay-out-0` | `order.topic` | `order.pay` | **无**（tj-trade 空壳） | `listenLessonPay-in-0` | 🟡 |
| `orderRefund-out-0` | `order.topic` | `order.refund` | **无**（tj-trade 空壳） | `listenLessonRefund-in-0` | 🟡 |
| `likeRecord-out-0` | `like.record.topic` | `NOTE.times.changed` | **无**（tj-remark 空壳） | 消费端绑的是 `QA.times.changed` | ⛔ key 不一致 |
| `orderDelay-out-0` | `trade.delay.topic` | `delay.order.query` | **无** | **无** | ⛔ |
| `paySuccess-out-0` | `pay.topic` | `pay.success` | **无**（tj-pay 空壳） | **无** | ⛔ |
| `refundChange-out-0` | `pay.topic` | `refund.status.change` | **无**（tj-pay 空壳） | **无** | ⛔ |
| `couponReceive-out-0` | `promotion.topic` | `coupon.receive` | **无**（tj-promotion 空壳） | **无** | ⛔ |
| `error-out-0` | `error.topic` | `error.#` | **无** | **无**（`error-in-0` 未声明） | ⛔ 零实现 |

绑定名常量统一定义在 `tj-common/.../Constants/MqConstants.java`。

---

## 4. 已接通 / 已就绪的链路

### 4.1 learning.topic：自产自消，异步加积分（✅ 5 条）

`tj-learning` 既发也收：业务动作写库后发一条事件，消费端异步加积分，避免把积分结算塞进主流程。

| routingKey | 生产者 | 积分类型 / 分值 | 每日上限 |
|---|---|---|---|
| `reply.new` | `InteractionReplyServiceImpl#saveReply` | QA / 5 | 20 |
| `sign.in` | `SignRecordServiceImpl` | SIGN / 消息自带 | 不限 |
| `section.learned` | `LearningRecordServiceImpl#addLearningRecord` | LEARNING / 10 | 50 |
| `note.new` | `NoteServiceImpl#saveNote` | NOTE / 3 | 20 |
| `note.gathered` | `NoteServiceImpl#gatherNote` | NOTE / 2 | 20 |

上限来自 `PointsRecordType`，即使消息重投也不会无限刷分。
5 个消费者各用独立 group，并用 `binding-routing-key` 收敛到各自的 key（规则 4、5）。

### 4.2 sms.direct：异步短信（✅）

`AsyncSmsClient#sendMessage` → `listenSmsMessage`（`SmsMessageProcessor`）。
两侧都显式声明 `exchange-type: direct`（规则 6）。

### 4.3 order.topic：消费端已就绪，等生产端（🟡）

`listenLessonPay`（加课到课表）/ `listenLessonRefund`（从课表移除课程）已改成 SCSt 函数并配好绑定，
只等 `tj-trade` 把订单域实现出来。

### 4.4 like.record.topic：消费端已就绪，但 key 对不上（⛔）

`listenReplyLikedTimesChange` 绑定的 key 是 `QA.times.changed`，而 `remark-service.yaml` 声明的生产者
key 是 `NOTE.times.changed`（见 5.4）。

---

## 5. 不通的链路与根因

### 5.1 根因一：5 个业务模块是空壳（不是"漏写一行 send"）

| 模块 | 现状 | 受影响的绑定 |
|---|---|---|
| `tj-trade` | 只有 `TjTradeApplication` | `orderPay` / `orderRefund` / `orderDelay` |
| `tj-pay`（api/domain/service） | 只有 3 个 `*Application` | `paySuccess` / `refundChange` |
| `tj-promotion` | 只有 `TjPromotionApplication` | `couponReceive` |
| `tj-remark` | 只有 `TjRemarkApplication` | `likeRecord` |
| `tj-search` | 只有 `TjSearchApplication`（课程索引走 Canal，不需要 MQ） | — |

这些模块的 **pom 依赖、Nacos 绑定、数据库表、gRPC 契约全都齐了**，唯独业务代码为零 ——
"线铺好了，电器没买"。对应的事件常量（`ORDER_*_OUT`、`PAY_SUCCESS_OUT`、`COUPON_RECEIVE_OUT` …）
在 Java 代码里引用次数都是 **0**。

### 5.2 根因二：`error.topic` 异常收集是"零实现"

没有表、没有实体/Mapper/Service/DTO、没有消费端（连 `error-in-0` 都没在 yaml 声明）、没有上报点。
`MqConstants` 里 6 个 `ERROR_*` 常量引用数全部为 0；`CommonExceptionAdvice`（Servlet 侧全局异常处理）
与 `GatewayExceptionHandler`（网关侧）都只打日志 + 返回 `R.error`，不含任何 MQ 调用。

要接通至少需要同时补三处：**存储端**（`tj_message` 建错误表 + 实体/Mapper）、
**消费端**（`message-service.yaml` 加 `error-in-0` + `function.definition` + `@Bean Consumer`）、
**生产端**（两个异常处理器里上报）。

### 5.3 根因三：course.topic 的消费端"有意不做"，但业务影响要分清

- **索引同步不走 MQ**：`docker/docker-compose.yaml` 的 Canal 只监听 `tj_course\..*`，
  由 `docker/canal-adapter/es7/course.yml` 把 `course` 表 upsert 进 ES。所以 `course.up/down/expire`
  的状态变化会自然同步到索引，**不需要 MQ 消费端**。
- **学员权益不走课程事件**：学员的学习有效期由 `learning_lesson.expire_time` 决定
  （下单支付时按课程的 `validDuration` 写入），与"课程完结/下架"无关。
  因此 `course.expire`（课程完结）、`course.down`（下架）**不应当**让已购学员失效 —— 这两个没有消费端是设计如此。
- **`course.delete` 暂时也不能消费**：`CourseServiceImpl#delete` 目前只删了草稿表，
  **根本没有删除 course 表**（与 Controller 注释"先去删除……再去删除草稿"不符）。
  在它真正删除课程之前，给它加消费端会把"某课程所有学员的课表置为已失效"，
  而课程其实还在 —— 这是有害的。所以先修 `tj-course` 的删除，再谈消费端。
- **另有一个非 MQ 缺陷已在本次修复**：`isLessonValid` 原先只判断"课表行是否存在"，
  既不校验 `expireTime` 也不看 `status`，导致**课程过期后学员仍可播放**。
  现已补齐校验，并在过期时把状态落库为 `LessonStatus.EXPIRED`（详见第 6 节）。

### 5.4 根因四：`like.record.topic` 的 routingKey 两边不一致

- `remark-service.yaml` 声明的 producer key 是 `NOTE.times.changed`；
- 全项目唯一监听该交换机的消费者 `listenReplyLikedTimesChange` 绑定的 key 是 `QA.times.changed`
  （把点赞数写回 `InteractionReply.likedTimes`）。

即：**`NOTE.times.changed` 既无生产者也无消费者**。且即使按 yaml 补上生产者，也没有队列会收到。
要接通必须同时新增消费端或统一 key —— 这是个需要业务决策的点（"笔记点赞数"落在哪张表？`Note` 实体目前没有 `likedTimes` 字段）。

---

## 6. 待办（按优先级）

| 优先级 | 事项 | 说明 |
|---|---|---|
| P0 | 实现 `tj-trade` 订单域 | `order.pay` 是唯一"消费端已就绪、只缺生产端"的链路 |
| P1 | 异常收集落地 | 见 5.2，三端全空，需先定表结构 |
| P2 | 对齐 `like.record.topic` 的 key | 见 5.4，需先定"笔记点赞数"存哪 |
| P2 | 修 `tj-course` 的课程删除 | 见 5.3：`delete` 没删 course 表；修完再给 `course.delete` 加消费端 |
| P2 | 清理死配置 | `courseNew-out-0` 无人发送；`MqConstants` 里 `ORDER_*_OUT` / `PAY_*` / `COUPON_*` / `LIKE_RECORD_OUT` / `ERROR_*` 等常量仍是"预留" |
| P2 | `tj-course` 缓存失效 | 全项目没有一个 `@CacheEvict`，上架/下架/完结/删除都不清缓存 |
| — | ~~课表过期仍可播放~~ | ✅ 本次已修：`isLessonValid` 校验 `status` + `expireTime`，并懒更新为 `EXPIRED` |
| — | ~~AMQP 混用~~ | ✅ 本次已改纯 SCSt：4 个 `@RabbitListener` 全部改写成 `@Bean Consumer<T>` |

---

## 7. 切换到纯 Stream 后需要在 broker 上做的清理

原来的 4 条 `@RabbitListener` 队列是**durable**的，改写成 SCSt 后新队列名变成
`<destination>.<group>`，**旧队列不会被自动删除，也不会再有人消费**；
但它们仍然绑定在同一个交换机上、key 也一样，因此**每个消息都会被复制一份进旧队列并无限堆积**
（典型的"消息泄漏 / 磁盘被悄悄吃满"）。

上线后请在 RabbitMQ 控制台（或 `rabbitmqctl`）删除这 4 条旧队列：

| 旧队列（`@RabbitListener` 声明） | 现在由谁消费 |
|---|---|
| `sms.message.queue` | `sms.direct.sms.message` |
| `learning.lesson.pay.queue` | `order.topic.learning.lesson.pay` |
| `learning.lesson.refund.queue` | `order.topic.learning.lesson.refund` |
| `qa.liked.times.queue` | `like.record.topic.qa.liked.times` |

> 注意：新队列因为 `shared-rabbitmq.yaml` 开了 `auto-bind-dlq`，声明时带了
> `x-dead-letter-exchange` 参数，与旧队列的参数不同 —— 所以**不能靠"复用同名队列"来平滑过渡**，
> 只能新建队列后删除旧的。

---

## 8. 新增一条 MQ 事件的 checklist

1. 在 `MqConstants.Binding` 加常量，命名 `<业务>-out-0`（与 yaml 的 key 一致）。
2. 在**生产者所在服务**的 yaml 里声明绑定，注意分成两层：
   ```yaml
   spring:
     cloud:
       stream:
         bindings:
           xxx-out-0: { destination: <交换机> }          # 核心命名空间
         rabbit:
           bindings:
             xxx-out-0:                                  # binder 专有属性写这里，否则无效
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
           definition: "<func>"                        # 多个函数用 ; 分隔
         bindings:
           <func>-in-0: { destination: <交换机>, group: <本消费者专属> }
         rabbit:
           bindings:
             <func>-in-0: { consumer: { binding-routing-key: "<routingKey>" } }
   ```
6. 自测：RabbitMQ 控制台确认**队列已建、且 binding routing key 正确**；在 `Exchanges` 里确认
   交换机类型与预期一致；发一条再确认消费日志。
7. 若该交换机是 `direct` 类型，生产端与消费端都要显式写 `exchange-type: direct`（规则 6）。

---

## 9. 排查手册

| 现象 | 排查方向 |
|---|---|
| 消息"发出去了但没人收到" | 绑定名是否在 yaml 声明过（规则 1）；routingKey 是否写在了 rabbit 命名空间（规则 2）；消费端 `binding-routing-key` 与生产端 key 是否一致 |
| 业务被执行了多次 | 消费端 group 是否与其他消费者重复（规则 4）；`binding-routing-key` 是否漏配导致收全量（规则 5） |
| 启动/发送报 `PRECONDITION_FAILED` | 交换机类型不一致（规则 6）；或队列属性（durable/DLX 参数）与既有队列不一致 |
| 反序列化异常 / 收到的对象字段全是 null | 消息体转换器（规则 7）；泛型载荷的目标类型推断 |
| 消费失败的消息去哪了 | `<destination>.<group>.dlq`（binder 自动 DLQ）；与 `error.topic` 无关（规则 8） |
| 改了消费方法名后不生效 | 绑定名跟着方法名变了：`function.definition` + `bindings` + `rabbit.bindings` 三处都要改（规则 3） |
| 磁盘被 MQ 占满 | 是否有"没人消费但仍在绑定中"的历史队列（第 7 节） |
