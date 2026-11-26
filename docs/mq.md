# 消息队列（RabbitMQ / Spring Cloud Stream）

> 项目：`TJ_Project_Api`
> 技术栈：**纯 Spring Cloud Stream（SCSt）+ RabbitMQ**。生产与消费两侧都是 SCSt，
> **不引入任何 Spring AMQP 组件**（没有 `@RabbitListener`、没有 `RabbitTemplate`、没有 `spring-boot-starter-amqp`）。
>
> 本文说明"消息怎么发、怎么收、每条绑定现在到底通不通"。
> **排查 MQ 不生效的问题，先看 §3 的矩阵。**
>
> 📌 **时效性**：§3–§5 已于 2026-10-12 按代码与 `docker/nacos/*.yaml` 复核并刷新
> （上一版有多处"生产者为空"的结论已过时，见 §3 的说明）。
> §0 为 2026-11-26 新增的概念说明（交换机 / routingKey / 两组配置的关系），不影响原有结论。

---

## 0. 概念速查：交换机、routingKey、配置怎么读

### 0.1 消息怎么走

发布一条消息的 API 只有三个参数，**exchange 就是交换机**：

```
channel.basicPublish(exchangeName, routingKey, body)
                      └ 发到哪家分拣站   └ 包裹上贴的标签
```

- **交换机**：具名分拣站，本身不存消息；生产者只知道它的名字(指定用哪个交换机)。
- **routingKey**：随消息走的字符串标签。交换机拿它和绑定规则比对，决定这条消息进哪些队列
  （可能 0 条，也可能多条）。它**不指定队列**，队列是由消费端的 binding 决定的。
- **binding**：事先挂在交换机上的规则："匹配这个 key 的消息，投到那条队列"。
- **队列**：真正存消息的地方，一个消费者（组）只从自己的队列取。

```
生产者 ──消息(带 routingKey)──> exchange ──按 binding 分拣──> 队列 A/B/… ──> 消费者
                                              └ 没有匹配 → 丢弃（不报错）
```

**匹配规则：只有出现通配符时，"段"才有意义。**

topic 交换机按**点分段**比较，`*` 和 `#` 是通配符：

| 写法 | 含义 | 匹配范围 |
| :--- | :--- | :--- |
| `note.new` | 没有通配符 → **整串相等** | 只匹配 `note.new`；不匹配 `note.new.extra`，也不匹配 `note.old` |
| `note.*` | `*` = 正好一段 | 匹配 `note.new`、`note.old`；不匹配 `note.a.b` |
| `note.#` | `#` = 零到多段 | 匹配 `note`、`note.new`、`note.a.b` |
| `#` | 任意 | 全部 |

**"一段"就是两个点之间（或开头/结尾之间）的那串字符**：
`section.learned` 是两段（`section` + `learned`），`note.new` 也是两段（`note` + `new`）。

> ⚠️ 本项目所有 key 都**不含通配符**，所以实际行为就是"整串相等"。
> `note.new` 里的点只是命名习惯（`<对象>.<动作>`），不会让 `note` 单独匹配到别的东西。

**一个交换机上挂了哪些 key。**

`learning.topic` 被 learning 服务的 5 组事件共用。生产端发出什么、消费端谁在收：

| 事件 | 生产端发出的 key | 消费端队列 | 队列登记的 key |
| :--- | :--- | :--- | :--- |
| 发布回复 | `reply.new` | `learning.topic.points.reply` | `reply.new` |
| 签到 | `sign.in` | `learning.topic.points.sign-in` | `sign.in` |
| 学完小节 | `section.learned` | `learning.topic.points.section` | `section.learned` |
| 发布笔记 | `note.new` | `learning.topic.points.note` | `note.new` |
| 笔记被收藏 | `note.gathered` | `learning.topic.points.note-gathered` | `note.gathered` |

左右两列是同一个字符串，但这是**配置上的巧合，不是引用关系** —— 交换机只做字符串比对。

拿三条消息走一遍：

| 消息带的 routingKey | 进 note 队列 | 进 reply 队列 | 结果 |
| :--- | :--- | :--- | :--- |
| `note.new` | ✅ | ❌ | 只进 note |
| `reply.new` | ❌ | ✅ | 只进 reply |
| `note.old` | ❌ | ❌ | 丢弃，不报错 |

反过来，如果消费端偷懒不配 `binding-routing-key`，默认值 `#` 会让每条队列
都收到全部消息 —— 这就是"重复消费"的来源。

**所以 routingKey 不是地址、不指向任何对象**：它唯一的作用，是让交换机拿去和
"队列登记的 key"做一次匹配。发布方和订阅方互不认识，靠这一个字符串对上暗号。

### 0.2 配置怎么读

**视角一：这就是一张 Map。**

`spring.cloud.stream.bindings` 下面每一项都是「绑定名 → 一组属性」：

```yaml
writeNote-out-0: { destination: learning.topic }
```

等价于：

```json
{ "writeNote-out-0": { "destination": "learning.topic" } }
```

- **key** = 绑定名，代码 `send("writeNote-out-0", ...)` 用的就是它；
- **value** = 这个绑定的属性对象；`destination` 是其中一个**字段**（不是方法），
  意思是"这个绑定的通用目标"——Rabbit 下填交换机名，Kafka 下填 topic 名。

所以 `noteGathered-out-0: { destination: learning.topic }` 读作：
"给名为 `noteGathered-out-0` 的绑定，设置通用目标为 `learning.topic`"。

**视角二：两组配置分工。** `spring.cloud.stream.rabbit.bindings` 是**另一张 Map，
key 相同**，value 里放 Rabbit 专属字段。

| | `spring.cloud.stream.bindings.<名>` | `spring.cloud.stream.rabbit.bindings.<名>` |
| :--- | :--- | :--- |
| 管什么 | 交换机名（destination）、消费组（group） | routingKey、exchange 类型、DLQ、延迟 |
| 换 Kafka | 仍然这么写 | 整段作废（Kafka 没有 routingKey） |

**两张表怎么合作：同一个名字被查两次。**

```
function.definition = listenWriteReplyMessage
        │ 推导出绑定名 listenWriteReplyMessage-in-0
        ▼
   ┌──────────────────────────────────────────────┐
   │ ① 核心表 bindings.<名>        → destination/group  │  建 exchange / queue / binding
   │ ② 扩展表 rabbit.bindings.<名> → binding-routing-key │  队列绑交换机时用哪个 key
   └──────────────────────────────────────────────┘
        │ 创建这条绑定时按同名各读一次，分别装进两个对象，一起交给 binder
        ▼
   RabbitBinder 真正在 broker 上建出 exchange / queue / binding
```

所以不是"两张表各自配了一份名字"，而是**绑定名是主键，框架拿它分别在两张表里各查一次**：
① 决定这条绑定**是什么**（发到哪、归哪个组），② 决定这条绑定在 Rabbit 上**怎么做**（用哪个
routingKey、交换机类型、要不要死信队列）。发送/消费时 binder 用的就是 ② 里的参数。

两条实用推论：

- **只有 ① 没有 ②**：绑定正常建立，② 里的字段全部走 Rabbit 默认值（最容易踩：routingKey 退化成交换机名）。
- **只有 ② 没有 ①**：这条绑定**不会被创建**（没有 destination 就不知道该发到哪），那段配置是废的。

`default` 是个特殊名字，作为兜底模板逐字段被具体绑定覆盖 —— 本项目用它统一设置
`rabbit.bindings.default.consumer.auto-bind-dlq: true`。

> 一个比喻：**核心表决定"隧道通向哪"**（发到哪个交换机、出口是哪个队列），
> **Rabbit 表决定"隧道是什么形状、里面怎么跑车"**（车上的标签 routingKey、分岔规则
> exchangeType、事故通道 DLQ、定时发车 delayed）。
> 注意不是"先建隧道再配置通车"——两张表在建隧道的那一刻一起被读，
> 所以 `exchange-type`、`delayed-exchange` 这类字段其实参与的是"建隧道"本身。

**`group` 和 `routingKey` 不是一回事。** 两个都写在消费端，但回答两个不同的问题：

| | 回答什么 | 改它会怎样 |
| :--- | :--- | :--- |
| `group` | 这条队列**归谁、叫什么**：队列名 `<destination>.<group>`；同 group 的多个实例竞争消费同一条队列，不同 group 各收一份 | 相当于换工位：会新建一条队列，老队列还在 |
| `binding-routing-key` | 这条队列**收什么**：登记在"队列 → 交换机"的绑定上，交换机按它筛消息 | 还是那条队列，但接的消息集合变了（可能重复或漏收） |

对称关系：

| | 决定"发到哪" | 决定"收什么 / 归谁" |
| :--- | :--- | :--- |
| 生产端 | `destination` = 交换机 | `routing-key-expression` = 标签 |
| 消费端 | `destination` + `group` = 队列名 | `binding-routing-key` = 筛子 |

一句话：**group 决定"筐是谁的"，routingKey 决定"什么消息能掉进这个筐"。**

> ⚠️ **常见误解：以为"多个消费者听同一条队列，再用 routingKey 分给对应的人"。**
> 做不到 —— `binding-routing-key` 作用在**交换机 → 队列**这一步。消息一旦进了队列，
> 队列里就只有 FIFO，没有"类型"了；同一条队列上的多个消费者是**竞争关系**（轮询拿消息），
> 不会按 routingKey 再过滤一次。
>
> 想让 4 类消息各归一个处理器，正确做法是 **4 条队列（4 个 group）**，每条队列在绑定时
> 登记各自的那个 key。项目里 learning 服务给 5 个事件配 5 个 `points.*` 组，就是这个原因。

逐字拆一条（Spring 接受点分键，下面等价于嵌套写法）：

```yaml
spring.cloud.stream.bindings.writeNote-out-0: { destination: learning.topic }
spring.cloud.stream.rabbit.bindings.writeNote-out-0:
  producer: { routing-key-expression: "'note.new'" }
```

| 片段 | 含义 |
| :--- | :--- |
| `writeNote-out-0` | 绑定名；代码 `mqHelper.send("writeNote-out-0", ...)` 用它 |
| `destination` | 通用"目标"；Rabbit 下 = **交换机名**，Kafka 下 = topic 名 |
| `learning.topic` | 自起的交换机名。`.` 是命名习惯，`topic` 后缀只是提醒类型 |
| `producer` | 生产侧配置块；入站绑定改看 `consumer` |
| `routing-key-expression` | 发送时算出 routingKey 的 SpEL 表达式 |
| `"'note.new'"` | 字符串字面量，求值 = `note.new`（YAML 剥外层引号，内层单引号是 SpEL 语法） |

完整流转（配置见 `learning-service.yaml`）：

```
send("writeNote-out-0") → exchange learning.topic，标签 note.new
  → 队列 learning.topic.points.note（group=points.note，以 note.new 绑上）
  → listenWriteNodeMessage 消费
```

三个默认值（不配就出事）：

- 生产端不配 `routing-key-expression`：key = destination（`learning.topic`），
  消费端按 `note.new` 绑的队列收不到；
- 消费端不配 `binding-routing-key`：默认 `#` 全收，同一交换机上的队列都会收到 → 重复消费；
- `exchange-type` 默认 `topic`，生产/消费两侧必须一致，否则 `PRECONDITION_FAILED`。

### 0.3 排错四条

1. 绑定名是否与 yaml 完全一致？写错会临时建同名交换机，消息进黑洞。
2. 队列建出来了吗？`rabbitmqctl list_queues name messages`。
3. 队列绑了什么 key？`rabbitmqctl list_bindings` 看 `routing_key` 列。
4. 生产端 key 与队列 key 在 topic 规则下匹配吗？

---

## 1. 接线模型

| 角色   | 实现                                                       | 位置                                                                     |
| ------ | ---------------------------------------------------------- | ------------------------------------------------------------------------ |
| 生产者 | `StreamMqHelper`（自动装配的 Bean，字段一般叫 `mqHelper`）  | `tj-common/.../Autoconfigure/Mq/StreamMqHelper.java`，Bean 见 `MqConfig` |
| 消费者 | SCSt 函数式：`@Bean Consumer<T>`，写在 `@Configuration` 类里 | 见 §4 的消费者清单                                                       |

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
> `(destination, routingKey)`，从配置上排除了"交换机传对、key 传错"的可能。
> **不要试图把 routingKey 加回方法签名** —— `StreamBridge` 只认绑定名，硬塞进来的 key 只会进消息头，
> 而 binder 默认不读那个头。

**总量**：19 个出站绑定、18 个入站绑定，分布在 9 个配置文件里
（`course` / `learning` / `message` / `pay` / `promotion` / `remark` / `search` / `trade` 各自的
`*-service.yaml`，加上 `shared-rabbitmq.yaml`）。

`shared-rabbitmq.yaml` 被 **11 个应用**通过 `optional:nacos:shared-rabbitmq.yaml` 引入：
tj-data、tj-user、tj-course、tj-pay、tj-exam、tj-learning、tj-message、tj-trade、tj-search、
tj-remark、tj-promotion。
**不引入它的是 tj-auth、tj-gateway、tj-media**（这三个不碰 MQ）。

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
   _（实例：`sms.direct` 两侧都显式声明 `exchange-type: direct`）_

7. **消息体统一由 fastjson2 编解码。**
   SCSt 默认用 Jackson，本项目通过 `Fastjson2MessageConverter`（注册见 `MqConfig`）覆盖它 ——
   按 SCSt 官方机制，自定义 `MessageConverter` Bean 会被插到转换器栈的**最前面**，优先级高于内置实现。
   这样 MQ 与 HTTP 两层（`Fastjson2Config`）行为一致。
   一处**有意差异**：HTTP 层开了 `WriteLongAsString` 以规避前端 JS 精度问题，MQ 只在服务端之间流转，
   仍用 JSON number。

8. **区分两种"死信"概念。**
   `shared-rabbitmq.yaml` 的 `auto-bind-dlq` / `republish-to-dlq` 是 **binder 机制**：消费失败重试耗尽后进
   `<destination>.<group>.dlq`。它和业务自建的 `error.topic` **没有任何关系**，不要混为一谈。

### 补充：延迟消息

`orderDelay-out-0` 需要延迟投递，它在**两处**开了 `delayed-exchange`：

- binder 级（`shared-rabbitmq.yaml`）—— 对该文件的所有引用方生效；
- 生产者级（`trade-service.yaml` 的 `orderDelay-out-0`）。

⚠️ 延迟交换机需要 broker 装 **rabbitmq_delayed_message_exchange 插件**。
Kubernetes 清单使用官方 `rabbitmq:3.12-management-alpine`，**没有装该插件**，
所以延迟投递在本地环境下不会按预期延迟（消息会立刻投递或直接失败）。上生产前务必确认插件已装。

---

## 3. 全量绑定矩阵（出站，19 条）

状态说明：✅ 生产与消费两端都已接通 ｜ 🟡 只有一端 ｜ ⛔ 完全无实现 ｜ 💀 死配置

| 绑定名                | destination            | routingKey             | 生产者                                                            | 消费者                                                                                | 状态 |
| --------------------- | ---------------------- | ---------------------- | ----------------------------------------------------------------- | ------------------------------------------------------------------------------------- | ---- |
| `courseNew-out-0`     | `course.topic`         | `course.new`           | **无**                                                            | 无                                                                                    | 💀   |
| `courseUp-out-0`      | `course.topic`         | `course.up`            | `CourseDraftServiceImpl:397`                                      | `listenCourseUp-in-0`（tj-search）                                                    | ✅   |
| `courseDown-out-0`    | `course.topic`         | `course.down`          | `CourseDraftServiceImpl:464`                                      | `listenCourseDown-in-0`（tj-search）                                                  | ✅   |
| `courseExpire-out-0`  | `course.topic`         | `course.expire`        | `CourseServiceImpl:523`                                           | `listenCourseExpire-in-0`（tj-search）                                                | ✅   |
| `courseDelete-out-0`  | `course.topic`         | `course.delete`        | `CourseServiceImpl:159`                                           | 无（原因见 §4.4）                                                                     | 🟡   |
| `writeReply-out-0`    | `learning.topic`       | `reply.new`            | `InteractionReplyServiceImpl:97`                                  | `listenWriteReplyMessage-in-0`                                                        | ✅   |
| `signIn-out-0`        | `learning.topic`       | `sign.in`              | `SignRecordServiceImpl:59`                                        | `listenSignInMessage-in-0`                                                            | ✅   |
| `learnSection-out-0`  | `learning.topic`       | `section.learned`      | `LearningRecordServiceImpl:85`                                    | `listenLearnSectionMessage-in-0`                                                      | ✅   |
| `writeNote-out-0`     | `learning.topic`       | `note.new`             | `NoteServiceImpl:79`                                              | `listenWriteNodeMessage-in-0`                                                         | ✅   |
| `noteGathered-out-0`  | `learning.topic`       | `note.gathered`        | `NoteServiceImpl:107`                                             | `listenNodeGatheredMessage-in-0`                                                      | ✅   |
| `sms-out-0`           | `sms.direct`           | `sms.message`          | `AsyncSmsClient:24`（真实调用方 `CodeServiceImpl:61`）             | `listenSmsMessage-in-0`                                                               | ✅   |
| `orderPay-out-0`      | `order.topic`          | `order.pay`            | `OrderServiceImpl:245, :502`                                      | `listenLessonPay-in-0`（tj-learning）、`listenOrderPay-in-0`（tj-search）              | ✅   |
| `orderRefund-out-0`   | `order.topic`          | `order.refund`         | `RefundApplyServiceImpl:529`                                      | `listenLessonRefund-in-0`（tj-learning）、`listenOrderRefund-in-0`（tj-search）        | ✅   |
| `orderDelay-out-0`    | `trade.delay.topic`    | `delay.order.query`    | `PayServiceImpl:150`（`sendDelayMessage`）                         | `listenOrderDelayQuery-in-0`（tj-trade）                                              | ✅   |
| `paySuccess-out-0`    | `pay.topic`            | `pay.success`          | `PayOrderServiceImpl:325`、`NotifyServiceImpl:127, :214`           | `listenPaySuccess-in-0`（tj-trade）                                                   | ✅   |
| `refundChange-out-0`  | `pay.topic`            | `refund.status.change` | `RefundOrderServiceImpl:313`、`NotifyServiceImpl:166`              | `listenRefundResult-in-0`（tj-trade）                                                 | ✅   |
| `couponReceive-out-0` | `promotion.topic`      | `coupon.receive`       | `UserCouponServiceImpl:104, :156`                                 | `listenCouponReceive-in-0`（tj-promotion）                                            | ✅   |
| `likeRecord-out-0`    | `like.record.topic`    | `QA.times.changed`     | `LikedRecordServiceImpl:72`、`LikedRecordServiceRedisImpl:410`     | `listenReplyLikedTimesChange-in-0`（tj-learning）                                     | ✅   |
| `error-out-0`         | `error.topic`          | `error.#`              | **无**                                                            | **无**（`error-in-0` 未在任何 yaml 声明）                                             | ⛔   |

绑定名常量统一定义在 `tj-common/.../Constants/MqConstants.java` 的 `Binding` 内部类（共 25 个）。

> ⚠️ **与本文档上一版的差异（重要）**：上一版把
> `orderPay` / `orderRefund` / `orderDelay` / `paySuccess` / `refundChange` / `couponReceive`
> 六行标成"生产者 = 无（模块空壳）、⛔ 断"，并声称相关事件常量"引用次数为 0"。
> **这些结论已过时**：`tj-trade` / `tj-pay` / `tj-promotion` 三个模块现在都已实现
> （分别有 57 / 51 / 55 个主源码文件），生产者均已落地，上表按代码逐个核对过。
> 同样过时的还有 §4 里"等 tj-trade 实现订单域"的说法。

### 3.1 只发不收的 `course.delete`

`courseDelete-out-0` 有真实生产端（`CourseServiceImpl:159`），但**故意没有消费端** ——
原因见 §4.4，不是遗漏。

### 3.2 入站绑定（18 条）不在此表

上表按"出站绑定名"组织。入站绑定名 = `<函数名>-in-0`，
队列名 = `destination.group`。完整清单见 §4 与各服务的 yaml。

---

## 4. 各链路现状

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
5 个消费者各用独立 group，并用 `binding-routing-key` 收敛到各自的 key（规则 4、5）：

| 消费者绑定名                          | group                |
| ------------------------------------- | -------------------- |
| `listenWriteReplyMessage-in-0`        | `points.reply`       |
| `listenSignInMessage-in-0`            | `points.sign-in`     |
| `listenLearnSectionMessage-in-0`      | `points.section`     |
| `listenWriteNodeMessage-in-0`         | `points.note`        |
| `listenNodeGatheredMessage-in-0`      | `points.note-gathered` |

### 4.2 sms.direct：异步短信（✅）

`AsyncSmsClient#sendMessage` → `listenSmsMessage`（`SmsMessageProcessor`，group `sms.message`）。
两侧都显式声明 `exchange-type: direct`（规则 6）。

### 4.3 order.topic：两端都已接通（✅ 2 条）

同一个交换机上有 **4 个**消费者，分属两个服务、各自独立 group（规则 4）：

| 消费者绑定名              | 所在服务    | group                    | routingKey     | 语义                            |
| ------------------------- | ----------- | ------------------------ | -------------- | ------------------------------- |
| `listenLessonPay-in-0`    | tj-learning | `learning.lesson.pay`    | `order.pay`    | 把课程加进学员课表              |
| `listenLessonRefund-in-0` | tj-learning | `learning.lesson.refund` | `order.refund` | 从学员课表移除课程              |
| `listenOrderPay-in-0`     | tj-search   | `search.order.pay`       | `order.pay`    | 课程销量 +1（ES painless 自增） |
| `listenOrderRefund-in-0`  | tj-search   | `search.order.refund`    | `order.refund` | 课程销量 -1（ES）               |

**不是只有 learning 在消费**：`order.pay` / `order.refund` 各有 learning 与 search 两个消费者，
所以两边的 group 必须不同，否则两个服务会抢同一条队列（规则 4）。

生产端在 `tj-trade`：`OrderServiceImpl:245, :502`（下单/支付成功路径）、
`RefundApplyServiceImpl:529`（退款）。

### 4.4 course.topic：下架/上架/完结进 ES（✅ 3 条 + 1 条只发不收）

`tj-search` 把老项目的 `CourseEventListener`（原 3 个 `@RabbitListener`）改写成 SCSt 函数式消费者
（`tj-search/.../Mq/CourseEventListener.java`），函数名与绑定名遵循规则 3：

| 绑定名（= `<函数名>-in-0`） | group（队列名 = `destination.group`） | routingKey      | 语义                                   |
| --------------------------- | ------------------------------------- | --------------- | -------------------------------------- |
| `listenCourseUp-in-0`       | `search.course.up`                    | `course.up`     | gRPC 取 `CourseSearchDTO` 写入 ES 索引 |
| `listenCourseDown-in-0`     | `search.course.down`                  | `course.down`   | 从 ES 索引删除该课程                   |
| `listenCourseExpire-in-0`   | `search.course.expire`                | `course.expire` | 同下架（复用 `handleCourseDelete`）    |

3 个消费者各用独立 group，且都用 `binding-routing-key` 收敛到自己的 key（规则 5）——
`course.topic` 上有 up/down/expire 三种消息，不收敛会让每条队列都收到全部三种。

**Canal 与 MQ 的分工（两者并存，不是二选一）**：

- **Canal**：只监听 `tj_course\..*`，由 `docker/canal-adapter/es7/course.yml` 把 `course` 表的
  **行字段** upsert 进 ES（`_index: course`、`_id: id`、`WHERE deleted = 0`）。
  它的 SQL **故意不含** `sold` / `teacher`：前者由订单事件自增、后者在 `course_teacher` 子表，
  由应用侧维护（避免 Canal 用单表行数据覆盖）。
- **MQ**：负责"上架 / 下架 / 完结"的**动作语义** —— 上架要把 `teacher` 等 Canal 拿不到的字段
  一起写进索引，下架/完结要把文档从索引里删掉。
- 结论：**改名、改价、换分类**这类非上下架的行字段变化靠 Canal；**上下架/完结**靠 MQ。

**`course.delete` 为什么没有消费端**：`CourseServiceImpl#delete` 目前只删了草稿表，
**根本没有删除 course 表**（与 Controller 注释"先去删除……再去删除草稿"不符）。
在它真正删除课程之前给它加消费端，会把"某课程所有学员的课表置为已失效"，
而课程其实还在 —— 这是有害的。**先修 `tj-course` 的删除，再谈消费端。**

**学员权益不走课程事件**：学员的学习有效期由 `learning_lesson.expire_time` 决定
（下单支付时按课程的 `validDuration` 写入），与"课程完结/下架"无关。
因此 `course.expire`、`course.down` **不应当**让已购学员失效 ——
这两个事件的消费者只动 ES 索引、不动学员课表，是**设计如此**。

### 4.5 pay.topic / trade.delay.topic：支付回调与延迟查单（✅ 3 条）

`tj-pay` 生产、`tj-trade` 消费：

| 绑定名                    | destination         | routingKey             | group                     |
| ------------------------- | ------------------- | ---------------------- | ------------------------- |
| `paySuccess-out-0`        | `pay.topic`         | `pay.success`          | —（出站）                 |
| `refundChange-out-0`      | `pay.topic`         | `refund.status.change` | —（出站）                 |
| `listenPaySuccess-in-0`   | `pay.topic`         | `pay.success`          | `trade.pay.success`       |
| `listenRefundResult-in-0` | `pay.topic`         | `refund.status.change` | `trade.refund.result`     |
| `orderDelay-out-0`        | `trade.delay.topic` | `delay.order.query`    | —（出站，需延迟插件）     |
| `listenOrderDelayQuery-in-0` | `trade.delay.topic` | `delay.order.query` | `trade.delay.order.query` |

⚠️ 延迟投递依赖 broker 装延迟插件，见 §2 末尾的补充说明。

### 4.6 promotion.topic：领券事件（✅）

`UserCouponServiceImpl:104, :156` 生产 → `listenCouponReceive-in-0`
（`PromotionMqHandler`，group `promotion-service-group`）消费。

### 4.7 like.record.topic：点赞数回写回答（✅）

`remark-service` 把 Redis ZSet 里的点赞数增量发到 `QA.times.changed`，
`listenReplyLikedTimesChange`（tj-learning，group `qa.liked.times`）消费后批量写回
`interaction_reply.liked_times`。

**两个生产者**（同一个绑定）：`LikedRecordServiceImpl:72`（`addLikeRecord`）与
`LikedRecordServiceRedisImpl:410`（`readLikedTimesAndSendMessage`，由 PowerJob 任务
`LikedTimesCheckJob` 驱动）。

> 老项目一次发两个 key（`QA.times.changed` 与 `NOTE.times.changed`）。新项目只发 QA：
> SCSt 的一个绑定名只能对应一个 routingKey，而 NOTE 既没有消费端、`Note` 也没有 `likedTimes` 字段，
> 把它塞进 QA 的 key 反而会污染 `interaction_reply`（详见 §6.2）。

### 4.8 error.topic：零实现（⛔）

没有表、没有实体/Mapper/Service/DTO、没有消费端（连 `error-in-0` 都没在任何 yaml 声明）、
没有上报点。要接通至少需要同时补三处：

1. **存储端**：`tj_message` 建错误表 + 实体/Mapper；
2. **消费端**：`message-service.yaml` 加 `error-in-0` + `function.definition` + `@Bean Consumer`；
3. **生产端**：在两个异常处理器里上报 ——
   `CommonExceptionAdvice`（Servlet 侧）与 `GatewayExceptionHandler`（网关侧）
   目前都只打日志 + 返回 `R.error`，**不含任何 MQ 调用**。

---

## 5. 排查手册

| 现象                                   | 排查方向                                                                                                                                |
| -------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------- |
| 消息"发出去了但没人收到"               | 绑定名是否在 yaml 声明过（规则 1）；routingKey 是否写在了 rabbit 命名空间（规则 2）；消费端 `binding-routing-key` 与生产端 key 是否一致 |
| 业务被执行了多次                       | 消费端 group 是否与其他消费者重复（规则 4）；`binding-routing-key` 是否漏配导致收全量（规则 5）                                         |
| 启动/发送报 `PRECONDITION_FAILED`      | 交换机类型不一致（规则 6）；或队列属性（durable/DLX 参数）与既有队列不一致                                                              |
| 反序列化异常 / 收到的对象字段全是 null | 消息体转换器（规则 7）；泛型载荷的目标类型推断                                                                                          |
| 消费失败的消息去哪了                   | `<destination>.<group>.dlq`（binder 自动 DLQ）；与 `error.topic` 无关（规则 8）                                                         |
| 改了消费方法名后不生效                 | 绑定名跟着方法名变了：`function.definition` + `bindings` + `rabbit.bindings` 三处都要改（规则 3）                                       |
| 延迟消息没有延迟                       | broker 是否装了 delayed-message 插件（默认镜像没有装，见 §2 补充）                                                         |
| 磁盘被 MQ 占满                         | 是否有"没人消费但仍在绑定中"的历史队列（§7）                                                                                            |

### 快速看当前 broker 的真实状态

```powershell
# 凭据：学习环境的运行 Secret 中是 admin / admin123，不是 guest/guest
$h = @{ Authorization = "Basic " + [Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("admin:admin123")) }
Invoke-RestMethod "http://127.0.0.1:15672/api/queues/%2F" -Headers $h |
    Sort-Object name | Format-Table name, durable, messages, consumers
```

```powershell
# 或走容器内 rabbitmqctl（不经 HTTP，没有认证问题）
docker exec TJ-rabbitmq rabbitmqctl list_queues -p / name durable messages consumers
```

> `guest` 默认只允许从 broker 本机 loopback 登录，从宿主机打 `127.0.0.1:15672` 会被直接拒
> （实测 401 `{"error":"not_authorized"}`）。

---

## 6. 历史问题记录（已修复，但值得知道）

### 6.1 `like.record.topic` 的 routingKey 两边不一致（✅ 已对齐）

- **原状**：`remark-service.yaml` 声明的 producer key 是 `NOTE.times.changed`；
  全项目唯一监听该交换机的消费者 `listenReplyLikedTimesChange` 绑定的 key 是 `QA.times.changed`。
  即 `NOTE.times.changed` 既无生产者也无消费者。
- **修复**：把 `remark-service.yaml` 的 `likeRecord-out-0` producer key 改成 `'QA.times.changed'`。
  **为什么按消费方改而不是给 NOTE 加消费端**：① 消费端与落库字段
  （`interaction_reply.liked_times`）都已存在，改一行配置即可打通；
  ② `Note` 实体**没有** `likedTimes` 字段，要补就得先定"笔记点赞数存哪张表"，
  属于业务决策，不该阻塞服务上线。

### 6.2 NOTE 的点赞数问题（已解决，且不需要给 `note` 加列）

原先"恢复 NOTE 链路需要三件事"（给 note 加 `liked_times` 列 / 加消费端 / 加 producer 绑定）
**已经作废**。因为 remark 侧新增了 gRPC `RemarkService.GetLikedTimes`：

- 它的数据源是**点赞集合的基数**：`SCARD likes:set:biz:type:{bizType}:{bizId}` ——
  实时点赞数由这个集合提供。待通知队列 `likes:times:type:*` 只保存需要同步的变化。
- `tj-learning` 的 `NoteVO.likedTimes` 与 `ReplyVO.likedTimes` 都改为**直接查它**
  （`bizType=NOTE` / `QA`），因此：**不需要**给 `tj_learning.note` 加 `liked_times` 列，
  **不需要**给 NOTE 加消费端与 producer 绑定。
- `interaction_reply.liked_times` 列与 `listenReplyLikedTimesChange` 消费端**保留**
  （DB 里仍有这份冗余），但它不再是出参来源。

`LikedTimesCheckJob` 当前只遍历 `LikeBizType.NOTIFIABLE` 中的 QA；NOTE 不写待通知队列，
也不会再借 QA 的消息通道发送。NOTE 的点赞数始终直接读取点赞集合的 `SCARD`。

每轮最多同步 30 条回答的点赞数。RabbitMQ 确认接收且成功路由后，任务才从 Redis 移除仍与本批次一致的计数。发送失败或超时时保留条目，发送期间出现的新计数也留给下一轮。更新使用点赞总数，重复投递同一批次不会累加。

> ⚠️ **查点赞数一律走 `GetLikedTimes`（SCARD），不要读 `likes:times:type:*` 这个 ZSet** ——
> 那是"待通知队列"而不是"点赞数存储"。若定时任务长期不调度，它会持续增长
> （一个业务对象一条记录，增长很慢）。

### 6.3 从 AMQP 混用切到纯 SCSt（✅ 已完成）

原来的 4 个 `@RabbitListener` 全部改写成 `@Bean Consumer<T>`。
现在全项目**没有**活着的 `@RabbitListener` / `RabbitTemplate`（只在 javadoc 里被提到）。
切换后遗留的孤儿队列清理步骤见 §7。

---

## 7. broker 清理：切换纯 Stream 后要删的 4 条孤儿队列

原来的 4 条 `@RabbitListener` 队列是 **durable** 的，改写成 SCSt 后新队列名变成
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

**白名单 / 黑名单**（用 §5 的命令列出来的每一条都要过一遍）：

- ✅ **只允许删上表那 4 个名字**；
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
# 等价写法（容器内；删之前先确认该队列上没有消费者）
docker exec TJ-rabbitmq rabbitmqctl delete_queue sms.message.queue
```

### 7.3 验证与不删的后果

```powershell
docker exec TJ-rabbitmq rabbitmqctl list_queues -p / name    # 这 4 个名字应当消失
```

**不删的后果**：队列仍绑在原交换机的原 routingKey 上，每条匹配的消息都会被**多复制一份**进去；
没有消费者 → 消息无限堆积 → broker 磁盘被悄悄吃满，一旦低于 `disk_free_limit`
会触发**全 broker 阻塞发布**（所有服务的发送端一起挂住）。SCSt 不会自动回收它们。

> **本次核对结论（2026-10-12，本机）**：`TJ-rabbitmq` 在运行，但管理 API 与 `rabbitmqctl`
> 都显示 vhost `/` 下队列数 = 0，启动日志里也不含这 4 个名字 ——
> 这 4 条历史队列在当前 broker 里**已经不存在**，因此**没有执行任何删除**。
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

3. 代码里 `mqHelper.send(MqConstants.Binding.XXX_OUT, payload)`，**不要写裸字符串**；
   需要延迟用 `sendDelayMessage`。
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

6. 自测：RabbitMQ 控制台确认**队列已建、且 binding routing key 正确**；
   在 `Exchanges` 里确认交换机类型与预期一致；发一条再确认消费日志。
7. 若该交换机是 `direct` 类型，生产端与消费端都要显式写 `exchange-type: direct`（规则 6）。
8. 若该消息由 **client 库**代发（如 `message-api` 里的 `AsyncSmsClient`），
   绑定要声明在 `shared-rabbitmq.yaml` 里，否则每个依赖该库的服务都要自己再抄一份（规则 1 的推论）。

---

## 9. 支付、退款和课表事件的一致性处理

RabbitMQ 事件不属于 Seata 的回滚范围。生产者提交本地数据库事务后才发送事件，消费者收到事件后再提交自己的本地事务。生产者数据库已经提交时，即使后续消费者失败，Seata 也无法撤回消费者已经写入的状态。

### 9.1 支付成功事件

支付回调先把支付单从待支付改为成功。支付事件发送失败时，支付单保持未完成通知状态，由 `payNotifyRetryHandler` 定期重投。交易服务只允许订单从待支付变为已支付，重复支付消息不会再次发送 `order.pay`。

### 9.2 退款状态事件

退款结果只能按允许的状态顺序推进。交易服务接受同意退款到成功或失败的迁移，已经完成的退款不会被迟到消息改回处理中。支付服务的 `refundNotifyRetryHandler` 会重投发送失败的终态事件，最多自动重试十次。

### 9.3 课表事件

学习服务在 `mq_consume_record` 中用消费组和事件键记录已经处理的订单事件，并在 `learning_lesson` 上用 `(user_id, course_id)` 唯一键防止重复新增。重复投递会直接结束，消息可以安全确认。当前订单事件的兼容键由事件类型和订单号组成，后续如果一笔订单允许多次退款，应把退款申请号加入事件体并作为事件键。

### 9.4 验收方法

1. 对同一个支付成功消息重复投递两次，交易订单只发生一次状态迁移，课表只新增一条。
2. 对同一个退款成功消息重复投递两次，退款申请和课表只发生一次终态变化。
3. 让 `StreamBridge.send` 返回失败，确认支付或退款通知状态进入失败状态。
4. 运行 PowerJob 补偿任务，确认事件重新投递，重复消费仍然安全。
5. 检查 RabbitMQ 的业务队列和死信队列，失败消息保留用于排查，补偿任务只处理数据库里仍未完成通知的记录。
