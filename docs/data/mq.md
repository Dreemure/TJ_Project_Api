# Spring Cloud Stream 与 RabbitMQ 绑定关系：推拉模式与可靠消息扩展

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：RabbitMQ 推拉模式、项目交换机与队列绑定、消费幂等、死信与排障。

本文以学习服务的回复积分和课表为例，说明 Spring Cloud Stream 如何把 Java 消费者接到 RabbitMQ。第 15 节介绍项目的死信配置和实际幂等边界。轮询、CDC 和 Redis Stream 的示例用于学习，支付、交易和促销服务的实际轮询发布器见 [Outbox 发布确认](outbox.md#发布确认与-correlationdata)。

## 1. 先记住整个通信流程

```text
Java 生产者：StreamBridge.send(绑定名, 消息)
    ↓
SCST 生产者绑定（获得交换机和 Routing Key）
    ↓
RabbitMQ 交换机（根据 Key 匹配队列的绑定规则）
    ↓
RabbitMQ 队列
    ↓
SCST 消费者输入绑定
    ↓
自动调用提前注册的 Consumer.accept(消息)
    ↓
执行 Lambda，调用 Spring 注入的 Service 实现对象
    ↓
默认 AUTO 确认模式下，正常处理结束后由框架发送 ACK
```

核心理解：**生产者通过绑定发送消息，绑定配置提供交换机和 Key；交换机通过 Key 找到匹配的队列；消费者通过监听队列获得消息。**

生产者与消费者没有固定的一对一关系。它们通过交换机、路由键及队列的绑定规则联系起来。

## 2. 生产者：通过绑定发送消息

学生发表回复后，`InteractionReplyServiceImpl.saveReply` 通过 `StreamMqHelper.send(WRITE_REPLY_OUT, userId)` 发消息。助手内部使用 `StreamBridge`，等价的简化调用如下。

```java
streamBridge.send("writeReply-out-0", 10086L);
```

其中 `10086L` 是用户 ID，`writeReply-out-0` 是 SCST 的输出绑定名称，不是交换机、队列或者 Routing Key。

YAML 中有两个地方配置这个绑定（以下均位于 `spring.cloud.stream` 下）：

```yaml
bindings:
  writeReply-out-0:
    destination: learning.topic

rabbit:
  bindings:
    writeReply-out-0:
      producer:
        routing-key-expression: "'reply.new'"
```

两个配置通过相同的名字 `writeReply-out-0` 联系起来。合起来看就是：

| 绑定名称 | 目标交换机 | 发送时携带的 Key |
| --- | --- | --- |
| `writeReply-out-0` | `learning.topic` | `reply.new` |

SCST 的 Rabbit Binder 根据配置，将消息发送到 `learning.topic`，携带 `reply.new` 这个 Key。生产者不需要知道消息最终进入哪个队列，也不需要知道消费者是谁。

用 Spring AMQP 直接发送时，等价的示意调用如下。

```java
rabbitTemplate.convertAndSend("learning.topic", "reply.new", 10086L);
```

区别在于 SCST 将交换机与 Routing Key 的配置从 Java 调用中分离了出来。

## 3. Routing Key 如何找到队列

现在来看消费者一侧的配置：

```yaml
bindings:
  listenWriteReplyMessage-in-0:
    destination: learning.topic
    group: points.reply

rabbit:
  bindings:
    listenWriteReplyMessage-in-0:
      consumer:
        binding-routing-key: 'reply.new'
```

默认情况下，Rabbit Binder 使用 `destination + "." + group` 作为命名消费组的队列名，因此这里的队列是 `learning.topic.points.reply`。消费者绑定使 SCST 监听这个队列，并由 Rabbit Binder 在默认自动声明设置下建立交换机、队列以及绑定关系。

`binding-routing-key: 'reply.new'` 是交换机与该队列之间的匹配规则，而不是消费者从队列取消息时使用的筛选条件。

```mermaid
flowchart TD
    P[writeReply-out-0] -->|Routing Key: reply.new| E[learning.topic 交换机]
    E -->|reply.new 匹配| Q1[learning.topic.points.reply]
    E -.->|sign.in 不匹配| Q2[learning.topic.points.sign-in]
    E -.->|note.new 不匹配| Q3[learning.topic.points.note]
    Q1 --> C[listenWriteReplyMessage]
```

在你这份配置中，绑定规则都是具体字符串，所以 `reply.new` 只会匹配图中的回复队列，不匹配签到和笔记队列。

用快递理解：生产者填写地址，交换机负责分拣，队列是快递站，消费者是站内工作人员。**地址决定快递送到哪个站，而不是决定站内哪个工作人员来处理。**

生产者使用 `routing-key-expression`，消费者侧使用 `binding-routing-key`：

- 前者决定发出的消息携带什么 Key。
- 后者决定交换机与队列之间的绑定规则接受什么 Key。
- 两者在 RabbitMQ 的交换机路由阶段完成匹配，而非在 Java 消费者内部匹配。

Key 是人为约定的字符串。只要交换机相同、Key 与绑定规则匹配，生产者和消费者的绑定名不需要一样。`routing-key-expression` 是 SpEL 表达式，`"'reply.new'"` 中外层双引号是 YAML 字符串写法，内层单引号则表示 SpEL 字符串常量；`binding-routing-key` 直接接收字符串。

## 4. group 为什么不能随便共用

`group` 负责区分消费组，默认参与决定队列名称；它不负责对消息进行业务分类。

### 不同业务使用不同 group

如果回复积分与签到积分使用不同 group，它们就会拥有不同队列，再分别使用 `reply.new` 和 `sign.in` 作为绑定规则，各自接收自己的消息。

### 相同队列上的多个消费者

如果两个消费者使用相同的 `destination` 和 `group`，默认会监听同一个队列。RabbitMQ 会在可接收消息的消费者之间分配消息，而不会再次根据 Key 判断哪个 Java 函数负责这条消息。

```text
同一个队列
    ├─ 消费者 A（可能处理消息 1）
    └─ 消费者 B（可能处理消息 2）
```

因此，同一业务的多个服务实例可以共用 group 来分担任务；不同业务若误用同一个 group，则可能由错误的处理器处理消息。

### 同一个 Key 可以对应多个队列

例如新增回复成就业务，只需增加一个独立的消费者和 group，并配置同样的 `reply.new` 绑定规则。原生产者无需修改，两个独立队列均可获得一份消息。新增函数式消费者还需加入 `function.definition`。

### 为什么要显式配置 binding-routing-key

通常非分区 Topic 交换机的默认绑定规则是 `#`，匹配任意数量的路由键分段。如果五个独立队列都使用 `#`，一条回复消息可能进入全部五个队列，造成错误积分、重复发放或消息类型转换失败。

## 5. function.definition：告诉 SCST 要使用哪些消费者

原配置中：

```yaml
function:
  definition: 'listenWriteReplyMessage;listenSignInMessage;listenLearnSectionMessage;listenWriteNodeMessage;listenNodeGatheredMessage;listenLessonPay;listenLessonRefund;listenReplyLikedTimesChange'
```

它是一份参与消息绑定的函数 Bean 名单，多个独立函数使用分号分隔。这里列出的八个函数来自三个消费类（归属见 YAML 注释）：

- `LearningPointsConsumer`：五个积分消费者。
- `LessonChangeListener`：支付、退款消费者。
- `LikeTimesChangeListener`：点赞数量变化消费者。

SCST 根据 Bean 名找到对应对象，并按默认规则生成输入绑定名：

```text
Java @Bean 名称：listenWriteReplyMessage
                          ↓ 默认追加 -in-0
SCST 输入绑定：listenWriteReplyMessage-in-0
                          ↓ 读取 bindings 和 rabbit.bindings
监听队列：learning.topic.points.reply
```

`in` 表示输入，`0` 表示第一个输入。函数名需要与 Bean 名一致，默认 Bean 名就是 `@Bean` 方法名（未显式指定其他名字时）。生产者若通过 `StreamBridge` 主动发送，则不需要把发送绑定名称列入此函数名单。

> 保留原 YAML 中的 `spring.cloud.stream.function.definition` 写法；当前常见官方配置路径是 `spring.cloud.function.definition`。是否需要迁移取决于实际 SCST 版本，本文未修改项目配置。

## 6. 为什么 @Bean 方法要 return 一个 Lambda

这是你提供的真实回复积分消费者：

```java
@Bean
public Consumer<Long> listenWriteReplyMessage() {
    return userId -> recordService.addPointsRecord(
            userId, 5, PointsRecordType.QA);
}
```

首先，`Consumer` 来自 Java 标准库：

```java
import java.util.function.Consumer;
```

其核心定义（省略其他方法）如下：

```java
@FunctionalInterface
public interface Consumer<T> {
    void accept(T t);
}
```

`Consumer<Long>` 是一个能够接收 Long 参数、不返回业务结果的函数式接口。Lambda 实现的是它唯一的抽象方法 `accept()`。

不用 Lambda，等价的业务写法是：

```java
@Bean
public Consumer<Long> listenWriteReplyMessage() {
    return new Consumer<Long>() {
        @Override
        public void accept(Long userId) {
            recordService.addPointsRecord(userId, 5, PointsRecordType.QA);
        }
    };
}
```

这时就能看出来，`return` 返回的其实是一个 Consumer 对象，而不是 `addPointsRecord()` 的执行结果。

### 项目启动阶段

Spring 调用 `listenWriteReplyMessage()`，将返回的 Consumer 对象保存在容器中。SCST 找到它，并建立输入绑定与队列监听关系。此时没有发放积分。

### 收到消息阶段

队列收到用户 ID 后，框架调用已经注册好的 Consumer。可以概念性地理解为：

```java
consumer.accept(10086L);
```

这时才会执行 Lambda 中的 `recordService.addPointsRecord(10086L, 5, PointsRecordType.QA)`。

**不是我们手动调用，也不是每收到一条消息就重新执行 @Bean 方法，而是 SCST 自动调用提前准备好的 Consumer 对象。**

从架构上看，这里的 Consumer 像 MQ 版本的 Controller：Controller 接收 HTTP 请求并调用 Service；Consumer 接收 MQ 消息并调用 Service。

### Service 为什么是接口，却能够执行业务逻辑？

你后来找到 `IPointsRecordService` 的实现类，因此这里存在两层接口调用：

```java
private final IPointsRecordService recordService;
```

`IPointsRecordService` 中的 `addPointsRecord(...)` 只有声明；实际方法体位于项目的实现类中。`@RequiredArgsConstructor` 为 final 字段生成构造方法，Spring 在创建 `LearningPointsConsumer` 时注入实现该接口的 Service Bean（可能是代理对象）。因此 Lambda 调用的是实际对象的业务逻辑，而不是执行接口里的空方法。

| 接口 | 实现方式 | 谁调用它 |
| --- | --- | --- |
| `Consumer<Long>` | Lambda 实现 `accept()` | SCST |
| `IPointsRecordService` | 项目中的 Service 实现类 | Lambda |

Spring 注册 Consumer 并注入 Service。消费时，`PointsRecordServiceImpl.addPointsRecord` 检查当日积分上限，写入 MySQL 积分记录，再累加 Redis 排行榜分数。 [积分类实现](../../tj-learning/src/main/java/com/tjxt/tjlearning/Service/Impl/PointsRecordServiceImpl.java#L39)

## 7. ACK：消息处理完成后如何确认

ACK 是消费者向 RabbitMQ 确认消息已经处理的机制，与 Java 的 `return` 无关。

默认 AUTO 模式下，对于这里的同步 Consumer，正常处理结束后，Rabbit Binder 底层的监听容器负责发送 ACK。业务代码无须显式确认。

概念性伪代码（并非框架源码）：

```java
try {
    consumer.accept(userId);
    sendAck();
} catch (Exception e) {
    handleFailure(e); // 依据配置执行重试、拒绝或死信等处理
}
```

`accept()` 返回类型是 `void`，框架通过方法正常结束或抛出异常来判断处理情况，不需要返回 `true`。如果业务方法吞掉异常并正常结束，框架可能仍将其视为消费成功。

| 概念 | 去向 | 作用 |
| --- | --- | --- |
| `return Consumer` | Spring 容器 | 启动时交付处理对象 |
| `void accept()` | 无业务返回值 | 消息到达后执行处理逻辑 |
| Consumer ACK | RabbitMQ | 确认消费完成 |
| Publisher Confirm | 生产者 | 确认 Broker 是否接管发布消息，不代表消费者已处理 |

未确认的消息处于 Unacked 状态，不是立刻无限重发。连接断开等情况下，未确认消息通常会重新入队；异常时的具体行为取决于重试和拒绝等配置。

积分写入数据库后、ACK 到达前，连接可能中断。重投时能否避免重复加分，取决于消费者有没有实现第 15 节的幂等判断。仓库的学习服务绑定沿用 Rabbit Binder 的默认 AUTO 确认模式。 [Rabbit Binder 消费者属性](https://docs.spring.io/spring-cloud-stream/reference/rabbit/rabbit_overview/rabbitmq-consumer-properties.html)

## 8. 整份 YAML 的业务对应关系

### 学习服务中的五种积分事件

| 生产者绑定 | Routing Key | group | Consumer Bean | 接收类型及处理 |
| --- | --- | --- | --- | --- |
| `writeReply-out-0` | `reply.new` | `points.reply` | `listenWriteReplyMessage` | Long，QA +5 |
| `signIn-out-0` | `sign.in` | `points.sign-in` | `listenSignInMessage` | SignInMessage，使用消息里的积分值 |
| `learnSection-out-0` | `section.learned` | `points.section` | `listenLearnSectionMessage` | Long，LEARNING +10 |
| `writeNote-out-0` | `note.new` | `points.note` | `listenWriteNodeMessage` | Long，NOTE +3 |
| `noteGathered-out-0` | `note.gathered` | `points.note-gathered` | `listenNodeGatheredMessage` | Long，NOTE +2 |

这五种事件都使用 `learning.topic` 交换机。消费者输入绑定名称是表中 Bean 名称加 `-in-0`。保留项目现有 `Node` 和 `Note` 的命名差异，不擅自更改。

### 其他服务发来的消息

| 交换机 | Routing Key | group | Consumer Bean |
| --- | --- | --- | --- |
| `order.topic` | `order.pay` | `learning.lesson.pay` | `listenLessonPay` |
| `order.topic` | `order.refund` | `learning.lesson.refund` | `listenLessonRefund` |
| `like.record.topic` | `QA.times.changed` | `qa.liked.times` | `listenReplyLikedTimesChange` |

支付和退款消息由交易服务发布，点赞数量变化由互动服务发布。课表消费者根据事件类型和订单 ID 识别重复消息，见第 15.10 节。

## 9. 最后用四段配置复习一次

下面只保留回复积分业务，配置路径与原文件一致：

```yaml
spring:
  cloud:
    stream:
      # 从 Spring 容器找到提前注册好的 Consumer 对象。
      function:
        definition: listenWriteReplyMessage

      bindings:
        # 生产者通过绑定名确定目标交换机。
        writeReply-out-0:
          destination: learning.topic

        # 消费者通过 destination 和 group 确定监听的队列。
        listenWriteReplyMessage-in-0:
          destination: learning.topic
          group: points.reply

      rabbit:
        bindings:
          # 生产者发送时携带的 Key。
          writeReply-out-0:
            producer:
              routing-key-expression: "'reply.new'"

          # 交换机到队列的 Key 匹配规则。
          listenWriteReplyMessage-in-0:
            consumer:
              binding-routing-key: 'reply.new'
```

## 10. 速查表

| 名称 | 一句话理解 |
| --- | --- |
| `Binder` | SCST 与具体 MQ 之间的适配器 |
| `Binding Name` | Java 代码与绑定配置关联的名称 |
| `destination` | Rabbit Binder 中对应目标交换机 |
| `routing-key-expression` | 发出的消息携带什么 Key |
| `group` | 消费组，默认参与决定队列名 |
| `binding-routing-key` | 交换机向队列投递消息时的匹配规则 |
| `@Bean` | 把方法返回的 Consumer 对象交给 Spring 容器 |
| `function.definition` | 告诉 SCST 哪些函数需要参与消息绑定 |
| `Consumer.accept()` | 执行提前定义好的 Lambda 处理逻辑 |
| `ACK` | 消费者向 MQ 确认消息已经处理 |

最后记住两句话：

**Key 决定消息进入哪些队列，队列决定哪些消费者有机会消费这条消息。**

**我们负责提前定义消息如何处理，SCST 负责在消息到达时调用 Consumer，并在默认确认模式下管理 ACK。**

## 11. 推模式和拉模式：先区分到底是谁在拉

前面的项目使用的是 RabbitMQ 消息驱动消费者：SCST 建立监听关系之后，Broker 主动投递消息，框架自动触发 `Consumer.accept()`。这是消费端的推模式（Push）。生产者使用 `StreamBridge` 则是业务代码主动发布消息的方式。

但“推”和“拉”不是整个系统只能二选一的属性。必须先明确讨论的是哪一段通信：

| 讨论的位置 | 推模式 | 拉模式 |
| --- | --- | --- |
| 数据库事件 → 消息发布器 | CDC 持续捕获提交的变更并交给发布器（从应用视角看是事件驱动） | 定时任务主动查询 Outbox 表 |
| RabbitMQ → 消费者 | Broker 主动投递，SCST 自动回调 Consumer | 消费者主动请求下一条消息 |
| Redis Stream → 消费者 | 这里不采用 Redis Pub/Sub 的推送机制 | 消费者通过 XREADGROUP 主动读取，可阻塞等待 |

**Outbox 的轮询拉取与 RabbitMQ 的消费拉取是两件事。** 完全可以让定时任务从 MySQL 拉取事件，然后通过 RabbitMQ 推送给积分消费者。这种组合不需要修改原来的 Consumer 监听机制。

### 11.1 RabbitMQ 真正的消费端拉模式

推模式是先订阅队列，再由 Broker 投递；拉模式则是消费者自己决定何时尝试获取消息。

```text
推：RabbitMQ 队列 → 主动投递 → SCST 自动调用 accept()
拉：Java 定时任务 / Worker → 主动请求队列 → 获取消息 → 执行业务 → ACK
```

RabbitMQ 原生 AMQP 0-9-1 使用 `basic.consume` 注册推送消费者，使用 `basic.get` 主动取消息。后者没有消息时可以返回空结果，频繁空轮询会产生开销；多数持续消费场景优先使用推模式配合 prefetch、并发数控制压力。

SCST 也提供 `PollableMessageSource`，用于由应用主动触发消费。以下是独立的教学配置，**不是在原消费者旁边直接增加一份配置**：

```yaml
spring:
  cloud:
    stream:
      pollable-source: replyPoll
      bindings:
        replyPoll-in-0:
          destination: learning.topic
          group: points.reply
      rabbit:
        bindings:
          replyPoll-in-0:
            consumer:
              binding-routing-key: 'reply.new'
```

```java
// 教学片段：将 replyPoll-in-0 对应的 PollableMessageSource
// 注入定时任务，再由任务调用 poll()。
// 启用 Spring Scheduling，并按实际 SCST 版本确认 Bean 名和 API。
@Scheduled(fixedDelay = 1000)
public void pollReply() {
    source.poll(message -> {
        Long userId = (Long) message.getPayload();
        recordService.addPointsRecord(userId, 5, PointsRecordType.QA);
    }, new ParameterizedTypeReference<Long>() {});
}
```

此时是任务主动调用 `poll()`，而不是等待框架直接触发原函数式 Consumer。示例假定消息可转换为 Long，异常和 ACK 仍需根据具体 pollable source 与 Binder 配置处理。若与原消费者同时监听同一个队列，两者会竞争消息；若要改成拉模式，应替换原输入绑定及函数名单中的对应消费者，而不是重复注册。

## 12. Transactional Outbox：先保证事件不因数据库与 MQ 双写而丢失

### 12.1 为什么直接发送消息可能出问题

假设发表回复的 Service 先写 MySQL，再发 MQ：

```java
// 教学示例，不是已核实的回复生产者源码
replyRepository.save(reply);
streamBridge.send("writeReply-out-0", userId);
```

数据库提交成功之后、消息发送之前，如果服务宕机，回复已经存在，但积分消费者永远不知道这条回复发生过。反过来，若先发 MQ 再提交数据库，数据库回滚时可能已经发放积分。

即使给方法添加 `@Transactional`，MySQL 的本地事务也不会自动把 RabbitMQ 的发布纳入同一原子事务。ACK 解决不了尚未成功发布的事件。

目前回复积分消息在 `saveReply` 的事务方法内直接发送，RabbitMQ 可能先收到消息，MySQL 事务随后才提交。下面用 Outbox 示范如何让回复和待发布事件一起提交。 [回复生产者](../../tj-learning/src/main/java/com/tjxt/tjlearning/Service/Impl/InteractionReplyServiceImpl.java#L58)

### 12.2 Outbox 的核心：业务数据和待发布事件一起落库

将业务写入和 Outbox 写入同一个 MySQL 数据库、同一个本地事务：

```java
@Transactional
public void writeReply(Reply reply) {
    replyRepository.save(reply);
    outboxRepository.insert(new OutboxEvent(
        UUID.randomUUID().toString(),
        "writeReply-out-0", // SCST 发送绑定名
        reply.getUserId()  // 教学简化的 payload
    ));
}
```

这里的 Repository 和 `OutboxEvent` 构造方式用于教学。项目里的支付、交易和促销服务通过 `OutboxWriter.append` 追加待发布事件。回复事件若采用 Outbox，应携带 `replyId` 或其他稳定的业务标识。

```text
MySQL 本地事务
    ├─ INSERT reply          写入实际回复
    └─ INSERT outbox_event   写入待发送的 reply.new 事件
           ↓
        一起提交 / 一起回滚
```

业务提交后，待发送事件就有了可靠的数据库记录。即使 MQ 暂时不可用，也可以之后再尝试发布。Outbox 是一种实现可靠事件发布与最终一致性的模式，不是让 MySQL、MQ 和消费者数据库同时完成强一致提交的分布式事务。

## 13. Outbox 实现方案一：轮询发布器（拉模式）

项目里的 `OutboxRelay` 用 Spring `@Scheduled` 扫描 MySQL 表，发布确认和失败后重试见 [Outbox 文档](outbox.md)。下面的表结构和逐行领取机制是轮询发布器的通用示例。

### 13.1 表结构示例

```sql
CREATE TABLE outbox_event (
    event_id       VARCHAR(64)  NOT NULL PRIMARY KEY,
    binding_name   VARCHAR(128) NOT NULL,
    payload        JSON         NOT NULL,
    status         VARCHAR(16)  NOT NULL DEFAULT 'PENDING',
    retry_count    INT          NOT NULL DEFAULT 0,
    next_retry_at  DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    lease_until    DATETIME(3)  NULL,
    claim_token    VARCHAR(64)  NULL,
    created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    sent_at        DATETIME(3)  NULL,
    last_error     VARCHAR(1024) NULL,
    KEY idx_due (status, next_retry_at, event_id),
    KEY idx_lease (status, lease_until)
);
```

状态示例：PENDING（待发送）、SENDING（已领取）、SENT（确认发布成功）、FAILED（超过重试上限，等待补偿）。具体表结构应结合项目 MySQL 版本、吞吐量及业务要求确定。

### 13.2 定时任务到底做了什么

```text
PowerJob / @Scheduled
    ↓ 主动拉取数据库中到期的 Outbox 事件
原子领取一批任务（标记 SENDING，记录租约与领取令牌）
    ↓ 提交领取事务，不长期占用数据库锁
根据 binding_name 通过 SCST 向 RabbitMQ 发布
    ↓ 等待对应事件的 Publisher Confirm，并检查不可路由返回
发布成功 → 将 Outbox 标记 SENT
发布失败 / 结果不确定 → 退避重试，必要时进入 FAILED
```

教学伪代码（非可直接运行的 API）：

```java
for (OutboxEvent event : claimDueEvents(100)) {
    try {
        // 保留相同 eventId，重试也使用同一个标识
        publishAndAwaitConfirmAndCheckReturns(event);
        markSentIfOwned(event.id(), event.claimToken());
    } catch (Exception ex) {
        scheduleRetryIfOwned(event.id(), event.claimToken(), ex);
    }
}
```

多个 Pod 并发调度时，MySQL 8 可考虑短事务中通过 `SELECT ... FOR UPDATE SKIP LOCKED` 领取任务，或用条件更新实现原子抢占；租约到期后重新领取，令牌防止旧 worker 覆盖新 worker 的状态。不能简单地让每个实例 `SELECT PENDING` 后直接发送，否则多个实例可能同时处理同一记录。

### 13.3 发布确认与消费 ACK

`StreamBridge.send()` 返回 `true` 后，Outbox 发布器用 `CorrelationData` 等待 RabbitMQ 回执。收到发布 ACK 且消息未被退回后，Relay 才把状态改为已发布。消费 ACK 是消费端处理消息后的确认。若在发布确认后、回写状态前宕机，Relay 会带原事件 ID 重发，消费者按该 ID 去重。两个编号及失败分支见 [发布确认与 CorrelationData](outbox.md#发布确认与-correlationdata)。

### 13.4 优缺点

- 优点：实现直观、复用 MySQL 和现有任务调度、发布失败容易追踪与补偿。
- 代价：轮询延迟、空轮询与数据库负担、并发领取、事件清理及状态维护。
- 优化：批量领取、失败指数退避、限制重试次数、监控最老待发事件、按业务需求处理顺序及归档。

**拉的是 MySQL 的 Outbox 表；从 RabbitMQ 到原积分 Consumer 仍然是推模式。**

## 14. Outbox 实现方案二：CDC / 事务日志订阅

另一种实现不需要业务程序定时查询 Outbox 表，而是读取 MySQL 的 binlog（事务变更日志），例如通过 Debezium 实现 CDC（Change Data Capture）。

```text
Service 本地事务：业务数据 + Outbox INSERT
    ↓ 事务提交
MySQL binlog
    ↓ CDC 连接器持续捕获 Outbox 事件
事件转换及发布组件（将 eventId、payload、路由信息映射到 MQ）
    ↓ 发布并确认，按可靠方式保存处理进度
RabbitMQ 交换机 → 队列 → SCST Consumer → Service → ACK
```

这里仍然是 Outbox，只是把“扫描 Outbox 表”的步骤替换成“捕获数据库提交的事件”。从业务应用角度是事件驱动的发布方案；底层 CDC 连接器如何读取日志不等于 RabbitMQ 消费端的 push/pull。

Debezium Outbox Event Router 可以转换 Outbox 事件，但它并不意味着现有 RabbitMQ Binder 自动拥有 CDC 能力。传统 Debezium/Kafka Connect 部署常将事件输出到 Kafka；若项目使用 RabbitMQ，需要选择支持 RabbitMQ 的实际部署/连接器，或者额外实现可靠桥接。不能仅添加一个配置就假设事件直接进入 `learning.topic`。

| 比较项 | 轮询发布器 | CDC / 日志订阅 |
| --- | --- | --- |
| 事件来源 | 主动查询 Outbox 表 | 读取已提交的事务变更 |
| 触发方式 | 定时扫描 | 持续捕获事件 |
| 延迟 | 受扫描间隔影响 | 通常更低，仍取决于连接器和发布链路 |
| 运维复杂度 | 调度、表状态、重试 | CDC 进程、日志保留、offset、桥接与监控 |
| 重复风险 | 发布后状态未更新 | 发布后进度未提交等场景 |
| 最终消费 | 可以继续用原 SCST 推模式 | 同样可以继续用原 SCST 推模式 |

对于希望控制服务数量、已经使用 MySQL 和 PowerJob 的项目，可以先考虑轮询 Outbox；CDC 是后续确有低延迟、大规模变更捕获需求时的可选方案，而不是必须引入的组件。

## 15. 重试、死信和消费幂等

消费失败时可以重试，重试耗尽后由死信队列保留失败消息。重试、断线重投和死信重放都可能再次调用业务方法，因此三条路径要共享同一个幂等判断。项目共享配置已设置 `auto-bind-dlq: true` 和 `republish-to-dlq: true`，有命名消费组且加载了该配置的绑定会声明死信资源，消费最终失败时由 Binder 重新发布并可附带异常信息。下面的原生 DLX 示例用 `republish-to-dlq: false` 演示由 Broker 负责转发时的行为。 [项目共享配置](../../docker/nacos/shared-rabbitmq.yaml) · [Rabbit Binder 消费者属性](https://docs.spring.io/spring-cloud-stream/reference/rabbit/rabbit_overview/rabbitmq-consumer-properties.html)

### 15.1 死信、死信交换机、死信队列分别是什么

| 名称 | 本质 | 作用 |
| --- | --- | --- |
| Dead Letter（死信） | 满足死信触发条件的消息 | 不再按原队列的正常流程处理 |
| DLX（Dead Letter Exchange） | 普通交换机 | 接收并重新路由死信 |
| DLQ（Dead Letter Queue） | 普通队列 | 存放被路由过来的死信，供后续处理 |

**死信机制并不是一种全新的通信机制，而是对消息再次执行一次交换机 → Routing Key → 队列的路由过程。** 死信交换机没有专门的交换机类型，示例中可使用 direct。

### 15.2 ACK、NACK、Reject 和 requeue 的关系

假设 RabbitMQ 已将用户 ID 10086 投递给回复积分消费者：

```java
@Bean
public Consumer<Long> listenWriteReplyMessage() {
    return userId -> recordService.addPointsRecord(
            userId, 5, PointsRecordType.QA);
}
```

消息投递后，在确认模式下，尚未确认的消息处于 Unacked 状态。正常情况下，Service 执行结束，监听容器发送 ACK。

| 操作 | 告诉 RabbitMQ 什么 | 后续行为 |
| --- | --- | --- |
| ACK | 处理完成 | 移除该投递对应的消息 |
| NACK / Reject，requeue=true | 拒绝此次处理，但允许重新入队 | 重新进入原队列，可能再次投递 |
| NACK / Reject，requeue=false | 拒绝，且不要重新入原队列 | 若配置有效 DLX，则执行死信路由，否则可能丢弃 |
| 暂时没有 ACK | 尚未确认 | 消息保持 Unacked；连接或 channel 关闭后通常重新入队 |

`basic.nack` 和 `basic.reject` 都能拒绝消息；前者支持通过 multiple 参数批量拒绝，后者针对单次投递。

**没有 ACK 不等于 NACK，NACK 也不一定等于死信。** 对消费失败这个场景而言，关键是拒绝时不允许重新入队。默认 AUTO 模式由框架负责协议操作，下面的伪代码仅帮助理解，不需要在当前 Consumer 里手动调用 channel。

```java
// 教学伪代码：假设已耗尽框架重试
try {
    consumer.accept(userId);
    channel.basicAck(deliveryTag, false);
} catch (Exception e) {
    channel.basicNack(deliveryTag, false, false);
    // 第二个 false: multiple=false，只处理当前投递
    // 第三个 false: requeue=false，不重新进入原队列
}
```

上述是概念示意，不代表 Spring 的真实异常处理源码，也不表示所有异常都会按同一方式处理。

### 15.3 RabbitMQ 什么时候会认定消息为死信

| 触发场景 | 原因标识 | 说明 |
| --- | --- | --- |
| 消费者拒绝且不重新入队 | rejected | basic.reject / basic.nack 的 requeue=false |
| 消息 TTL 到期 | expired | 队列中消息的有效期结束；不是消费者执行超时 |
| 队列容量超限导致消息淘汰 | maxlen | 取决于队列的 overflow 等策略，并非所有超限配置都会产生死信 |
| Quorum Queue 超过投递次数限制 | delivery_limit | 取决于队列类型、Broker 版本和 delivery-limit 配置 |

队列自身过期并被删除不等同于消息 TTL 过期，不能指望队列删除时所有消息都进入 DLQ。未匹配任何正常队列的发布消息也不会仅因为无法路由就自动成为死信，应通过 mandatory / publisher returns 等发布端机制处理。

### 15.4 到底是谁把消息发送到死信交换机？

回顾正常链路：

```text
生产者通过 writeReply-out-0 发送消息
    ↓ Exchange=learning.topic，Routing Key=reply.new
正常交换机 learning.topic
    ↓ 匹配 reply.new
正常队列 learning.topic.points.reply
    ↓
SCST → Consumer.accept(10086L) → Service
```

要让正常队列支持原生死信，需要为**正常队列本身**指定两个参数（或使用 RabbitMQ policy）：

```text
正常队列：learning.topic.points.reply
    x-dead-letter-exchange = learning.dlx
    x-dead-letter-routing-key = points.reply.failed
```

同时创建 `learning.dlx` 交换机和 `learning.topic.points.reply.dlq` 队列，并用 `points.reply.failed` 将两者绑定。

这两个参数和正常消息发送配置非常类似：一个决定死信重新发往哪个交换机，一个决定重新路由时携带什么 Key。它们不是给正常生产者配置的，而是给原队列配置的。若没有单独指定死信 Routing Key，Broker 通常使用原消息的路由键进行死信路由。

当框架最终拒绝消息且 `requeue=false` 时：

1. RabbitMQ 收到拒绝请求，正常队列中的该消息进入死信处理流程。
2. RabbitMQ 查找该正常队列配置的死信交换机和死信 Routing Key。
3. RabbitMQ 自己将消息重新发布到 `learning.dlx`，携带 `points.reply.failed`。
4. DLX 按普通交换机的规则匹配队列绑定，消息进入 `learning.topic.points.reply.dlq`。
5. 消息在 DLQ 中等待后续排查或补偿。如果没有消费者监听，它不会自行执行业务代码。

```mermaid
flowchart TD
    P[原生产者] -->|reply.new| E[正常交换机 learning.topic]
    E -->|reply.new| Q[正常队列 learning.topic.points.reply]
    Q --> C[SCST Consumer]
    C -->|成功| A[ACK 正常结束]
    C -->|失败且重试耗尽| N[NACK / Reject requeue=false]
    N --> R[Broker 读取原队列死信配置]
    R -->|points.reply.failed| X[死信交换机 learning.dlx]
    X -->|匹配 points.reply.failed| D[死信队列 learning.topic.points.reply.dlq]
    D --> H[人工排查 / 独立补偿程序]
```

**原生死信路径中，Consumer 不需要再次调用 StreamBridge；RabbitMQ 自己承担第二次发布和路由。** 原生产者也无需感知死信机制。若死信交换机不存在、没有匹配队列或转发失败，消息可能丢失；普通原生 DLX 转发不能等同于可靠发布确认。对严格可靠性需求，可评估支持 at-least-once dead-lettering 的 Quorum Queue 配置，并处理重复风险。

### 15.5 SCST 如何配置这套死信机制

下面是对现有回复积分绑定的增量示例，不是替换整个 YAML。显式指定 DLX、DLQ 与死信 Key，是为了看清第二条路由链路，实际命名可以自行约定。

```yaml
spring:
  cloud:
    stream:
      bindings:
        listenWriteReplyMessage-in-0:
          destination: learning.topic
          group: points.reply
          consumer:
            max-attempts: 3                 # 含首次，一共尝试 3 次
            back-off-initial-interval: 1000 # 第一次重试等待 1 秒
            back-off-multiplier: 2.0        # 第二次等待 2 秒
            back-off-max-interval: 10000
      rabbit:
        bindings:
          listenWriteReplyMessage-in-0:
            consumer:
              binding-routing-key: 'reply.new'
              acknowledge-mode: AUTO
              auto-bind-dlq: true
              dead-letter-exchange: learning.dlx
              dead-letter-exchange-type: direct
              dead-letter-routing-key: points.reply.failed
              dead-letter-queue-name: learning.topic.points.reply.dlq
              republish-to-dlq: false
              requeue-rejected: false
```

| 属性 | 用你已经理解的绑定思想解释 |
| --- | --- |
| auto-bind-dlq | 让 Binder 自动声明死信基础设施及绑定关系 |
| dead-letter-exchange | 原队列产生死信时发往哪个交换机 |
| dead-letter-exchange-type | 死信交换机采用何种路由类型 |
| dead-letter-routing-key | 死信重新路由时携带的 Key，同时用于此自动声明的 DLQ 绑定 |
| dead-letter-queue-name | 最终存放死信的队列名称 |
| republish-to-dlq: false | 在本示例中选择 Broker 原生死信，而非 Binder 主动重新发布 |
| requeue-rejected: false | 普通最终拒绝不再重新投递到原队列 |
| max-attempts: 3 | 对可重试的异常，最多进行三次业务处理（含首次） |

上述配置基于 Rabbit Binder 常用属性。项目版本、全局策略和自定义错误处理器未核实；现有队列参数不一致可能导致 PRECONDITION_FAILED，不能直接假定修改 YAML 就能无损变更已有队列。RabbitMQ policy 是另一种管理原生死信参数的方法，已有队列的策略变更通常比硬编码队列参数更灵活。

### 15.6 三次重试究竟是在哪里发生的

假设增加积分时数据库连接失败，且该异常允许重试：

```text
RabbitMQ 投递消息一次（此时 Unacked）
    ↓
SCST 调用 Consumer.accept()：第 1 次，失败
    ↓ 等待 1 秒
SCST 再调用消费逻辑：第 2 次，失败
    ↓ 等待 2 秒
SCST 再调用消费逻辑：第 3 次，失败
    ↓ 重试耗尽
监听容器最终拒绝消息且不重新入队
    ↓
RabbitMQ 重新路由至 DLX → DLQ
```

这里是框架内部的同步重试，并不代表 RabbitMQ 向正常队列重新发布了三次。任何一次成功结束，就可按正常消费流程确认，不需要进入死信处理。不可重试异常可能提前进入失败处理。若启用重新入队，Broker 重投是另一层机制，可能造成反复投递，不能把它与 max-attempts 混为一谈。

### 15.7 SCST 的另一种失败处理：republish-to-dlq=true

Rabbit Binder 还可以在最终消费失败时由应用侧的失败恢复组件主动发布失败消息到 DLX / DLQ，附带异常上下文。两种路径应分清：

| 比较项 | republish-to-dlq=false（本节示例） | republish-to-dlq=true |
| --- | --- | --- |
| 谁重新发布失败消息 | RabbitMQ Broker | SCST Rabbit Binder 的恢复组件 |
| 原消息如何结束 | 最终拒绝且不重新入队，触发原生死信 | 恢复发布成功后通常确认原消息，失败按配置处理 |
| 诊断信息 | Broker 的 x-death 等死信历史 | 可附加异常消息、堆栈、原交换机及原 Key 等信息 |
| 可靠性 | 取决于 Broker 死信策略与队列类型 | 需考虑恢复发布的 confirms / returns 及失败处理 |

Binder 主动重新发布并非 Broker 原生 dead-lettering，所以不能假定它会自动增加原生 `x-death` 次数。原生 `x-death.count` 也不是 SCST 内部每次重试的次数，而是按队列和原因聚合记录的死信次数。常见原因包括 rejected、expired 等。

### 15.8 死信队列中的消息最终怎么处理？

死信队列默认不会自动把消息送回正常队列。你可以把它当作失败事件的隔离区：

- 在 RabbitMQ 管理页面查看 Ready / Unacked 数量、消息头和消息体；不要无意中确认并删除排查所需的消息。
- 通过日志、告警与异常信息定位问题，例如数据库不可用、消息格式错误、业务校验失败。
- 修复可恢复的问题后，通过独立补偿程序或人工操作重新发布消息。可向默认交换机（名称为空字符串）以原队列名称为 Routing Key 进行定向投递，或用专用补偿交换机；直接发回原业务交换机可能让其他已处理成功的业务队列也再次收到消息。
- 补偿时保留稳定 eventId，使用业务幂等避免重复增加积分。确认补偿发布可靠后再确认 DLQ 中的原失败消息；两步之间仍有重复风险。
- 永久失败的消息应保留必要记录并交给人工处置，不要无限重放。

### 15.9 为什么死信还能用于延迟重试？

因为 TTL 过期也是原生死信触发条件。可以额外设计一个**专门用于等待的重试队列**，让它不被普通消费者立即取走，并设置消息 TTL（例如 30 秒）。这个等待队列自身配置 DLX 和死信 Key，指向正常业务队列的路由。

```text
正常队列 → Consumer 最终失败
    ↓ 通过配置的重试路由
等待队列（TTL = 30 秒；没有普通消费者立即取走）
    ↓ 消息过期，RabbitMQ 再次执行死信路由
重试返回交换机 → 正常队列 → Consumer 再次处理
```

但这个结构若不加控制，会让失败消息形成循环。实际设计要有明确的总次数上限（例如通过独立补偿处理器与可靠记录控制），超过上限进入最终 DLQ，而不是永久回到正常队列。不要把等待队列与最终隔离 DLQ 混为一谈，也不要假设单靠 TTL 和 DLX 自动实现最大重试次数。

### 15.10 幂等和死信重放

幂等在这里指**同一个业务事件反复送达，最终只产生一份业务效果**。例如回复 123 和回复 124 都由用户 10086 发表，两次都应该得到积分。可用 `reply:123` 和 `reply:124` 区分这两次事件。消息第一次发布、自动重试或从死信队列重发时，都使用原来的事件 ID。路由键 `reply.new` 负责把同类事件送进同一队列，用户 ID 负责指明给谁加分。

对加分这类累加操作，可在一个 MySQL 事务中先用 `(consumer_group, event_id)` 唯一键插入消费记录，再写积分明细。只有成功插入的消费者执行加分。并发收到同一事件时，由数据库唯一键裁定谁能写入。业务处理抛错时，让事务把消费记录和积分一并回滚，框架据此重试。事务提交后，由 AUTO 模式确认消息。

| 消息再次出现时 | 数据库里有什么 | 消费者怎么处理 |
| --- | --- | --- |
| 第一次处理时数据库报错，事务回滚 | 没有消费记录，也没有积分 | 重试时重新执行 |
| 积分已提交，消费者在发 ACK 前退出 | 消费记录和积分都在 | 重投时识别同一事件，跳过加分并正常确认 |
| 应用在多次失败后把消息发到了 DLQ | 以业务数据库的已提交记录为准 | 修复故障后用原事件 ID 重放，仍走同一套判断 |

如果把去重标记提前写到 Redis，进程写完标记就宕机时，重试会跳过尚未入库的业务。去重和业务写入放在同一个 MySQL 事务可以关闭这个窗口。排行榜是 Redis 中另一份数据，单靠 MySQL 事务无法使 `ZINCRBY` 与积分明细一起提交。要补齐这条链路，可以用数据库累计分覆盖榜单，或把榜单更新作为独立的可重试事件处理，避免直接重复执行加数。

**本项目已经采用的例子**是课表支付与退款。监听器按订单生成 `order.pay:<订单ID>` 或 `order.refund:<订单ID>`。课表服务在本地事务里写入 `tj_learning.mq_consume_record`，与课表变更一起提交。如果处理逻辑只是写日志后正常返回，框架会按成功处理，消息也就不会进入死信流程。例如课表监听器对部分字段缺失的消息会直接返回。 [课表监听器](../../tj-learning/src/main/java/com/tjxt/tjlearning/Mq/LessonChangeListener.java) · [去重表](../../db/schema.sql#L2874)

**回复积分目前只收到 `userId`**，`addPointsRecord` 有每日积分上限，但没有用回复 ID 去重。对于只存了用户 ID 的历史死信，仅凭消息体无法确定哪条回复需要补分。重放前应先从业务记录确认原事件。上面的 `reply:<回复ID>` 和事务去重是这条链路的教学设计。 [回复生产者](../../tj-learning/src/main/java/com/tjxt/tjlearning/Service/Impl/InteractionReplyServiceImpl.java#L94) · [积分消费者](../../tj-learning/src/main/java/com/tjxt/tjlearning/Mq/LearningPointsConsumer.java#L18)

**正常消息的 Exchange 和 Key 由生产者绑定提供；原生死信的 Exchange 和 Key 由产生死信的队列配置提供。** Outbox 解决发布失败；重试尝试恢复业务处理；死信负责重新路由和隔离；后续补偿与幂等仍需应用设计。

参考：[RabbitMQ Dead Letter Exchanges](https://www.rabbitmq.com/docs/dlx)、[Consumer Acknowledgements and Publisher Confirms](https://www.rabbitmq.com/docs/confirms)、[Spring Cloud Stream Rabbit Binder](https://docs.spring.io/spring-cloud-stream-binder-rabbit/docs/current/reference/html/README.html)。

## 16. Redis Stream：另一种可主动拉取的消息通道

Redis Stream 是可追加的消息日志。下面从消息系统的角度对照 RabbitMQ，记不清 Stream Key、记录 ID、消费组或接管过程时，可以参考 [缓存文档的 Redis Stream 实操](cache.md#8-redis-stream)。

### 16.1 用现有 MQ 知识对照 Redis Stream

| RabbitMQ | Redis Stream 中的类似概念 | 区别 |
| --- | --- | --- |
| Queue | Stream key | Stream 是日志，一个 Stream 可有多个独立消费组 |
| Consumer group（SCST 概念） | Redis consumer group | Redis 同组分担、不同组各自维护读取进度 |
| 消费组管理 | XGROUP CREATE / SETID / DESTROY / CREATECONSUMER | 建组定起点、改起点重放、删组（进度与 PEL 一起消失）、预建消费者 |
| 发布消息 | XADD | 将一条记录追加到指定 Stream；可带 `MAXLEN ~ N` 顺手裁剪 |
| Broker 推送 / basic.get | XREADGROUP | 客户端主动请求，可阻塞等待 |
| Unacked | PEL（Pending Entries List） | 跟踪组内已交付但未确认的记录 |
| Consumer ACK | XACK | 从该组的 PEL 移除待确认记录，不删除 Stream 原记录 |
| 重新投递 | XAUTOCLAIM / XCLAIM | 主动接管长时间未确认的任务 |
| 待确认查询 | XPENDING | 摘要与明细，可按空闲时间和消费者过滤 |
| 裁剪与删除 | XTRIM / XDEL | 控制保留长度；只删正文，不清理 PEL |
| 监控 | XLEN / XINFO STREAM / GROUPS / CONSUMERS | 长度、`lag`、`pending`、消费者空闲时间 |
| 不经组直读 | XREAD / XRANGE / XREVRANGE | 无 PEL、无确认语义，适合排查、回放与演示 |
| DLQ | 自己设计失败 Stream | 没有 RabbitMQ DLX/DLQ 那样的通用自动路由机制 |

Redis Stream 没有 RabbitMQ Topic Exchange 那套 Routing Key 到队列的绑定关系。可以按业务拆分 Stream key，例如 `learning:reply:events` 和 `learning:sign-in:events`；也可以在记录里携带 eventType，由应用自行选择处理逻辑。不同消费组本身不按 eventType 自动过滤。

### 16.2 实际命令演示：发表回复后加积分

```redis
# 建立积分消费组，0 表示允许读取已存在的记录
XGROUP CREATE learning:reply:events points 0 MKSTREAM

# 生产者追加一条事件；* 让 Redis 生成 Stream 记录 ID
XADD learning:reply:events * eventId reply-123 userId 10086 points 5

# Worker 主动拉取新消息，最多等待 2 秒
XREADGROUP GROUP points worker-1 COUNT 10 BLOCK 2000 STREAMS learning:reply:events >
```

假设 Redis 返回记录 ID `1760000000000-0`，执行积分逻辑并提交数据库事务后才确认：

```redis
XACK learning:reply:events points 1760000000000-0
```

`>` 指组内尚未交付的新记录。已经交付但未确认的记录会留在 PEL 中；仅循环读取 `>` 不会自动重试所有 PEL 记录。

```redis
# 查看待确认记录
XPENDING learning:reply:events points

# Redis 6.2+：接管超过 60 秒未确认的记录
XAUTOCLAIM learning:reply:events points worker-2 60000 0-0 COUNT 10
```

`XAUTOCLAIM` 返回的记录需要重新处理，之后仍要 XACK；批量扫描需继续使用返回的游标。超过重试阈值的记录可写入 `learning:reply:failed` 后再确认原记录；失败转移需要可靠性与去重设计，不能先 ACK 再写失败记录。Redis Cluster 若要用 Lua 原子完成多个 key 操作，还要保证相关 key 位于同一 hash slot。

Stream 会一直增长，需要定期裁剪：

```redis
# 保留最近约 1000 条；~ 表示近似裁剪，可能略多或略少
XTRIM learning:reply:events MAXLEN ~ 1000
```

裁剪只删正文、不清理 PEL；其他消费组也会失去被裁掉的记录，裁剪点要兼顾最老待确认记录与重放需求（见 [缓存文档的保留与监控](cache.md#83-记录状态保留与监控)）。不要裁掉仍待重放或待确认的记录。

### 16.3 Spring Boot 中如何使用

可以使用 Spring Data Redis 的 `StringRedisTemplate.opsForStream()` 发布、读取和确认，或者使用 `StreamMessageListenerContainer` 封装阻塞读取循环。

```java
// 教学示意：API 细节按实际 Spring Data Redis 版本调整
redisTemplate.opsForStream().add(
    "learning:reply:events",
    Map.of("eventId", "reply-123", "userId", "10086", "points", "5")
);
```

消费端的职责仍然和原 Consumer 一样：获得消息 → 调用 Service → 数据库提交成功 → ACK。只是读取消息的底层机制和确认 API 不同。不能假设现有 SCST Rabbit Binder 配置直接适用于 Redis Stream。

### 16.4 如何与 RabbitMQ / Outbox 配合，而不是无意义地叠加

**方案 A：RabbitMQ 承担跨服务业务事件，Redis Stream 承担另一类独立任务。**

```text
回复、支付、退款 → MySQL Outbox → RabbitMQ → 各业务消费者
独立的 AI 后台任务或可重建的异步任务 → Redis Stream → 专用 Worker
```

职责不同，不要求所有事件都经过两个消息系统。对于不可丢的 Redis 任务，同样可采用数据库 Outbox 或其他可靠提交机制，不能因 Redis 已存在就默认任务可靠。

**方案 B：Outbox 的目标消息通道改成 Redis Stream。**

```text
MySQL 本地事务（业务 + Outbox）
    ↓ 定时轮询 / CDC 发布组件
XADD Redis Stream（保留 eventId）
    ↓ Worker 使用 XREADGROUP 拉取
数据库事务中幂等执行业务
    ↓ XACK
```

发布器在确认 `XADD` 成功并满足业务所需的 Redis 持久化、复制可靠性策略后更新发布进度。`XADD` 响应不等于绝对落盘或故障切换不丢。需要评估 AOF、复制、内存限制、淘汰策略、Stream 保留周期和未确认任务恢复；不要在 PEL 尚需要记录内容时盲目裁剪 Stream。

**方案 C：RabbitMQ 转 Redis Stream 作为任务分流桥接（只有确实需要二次缓冲时）。**

```text
RabbitMQ → 桥接 Consumer → XADD Redis Stream → RabbitMQ ACK
                                      ↓
                             专用 Worker 拉取 → 执行业务 → XACK
```

桥接消费者应先成功交付 Redis，再确认 RabbitMQ；若 Redis 写成功但 RabbitMQ ACK 前宕机，会发生重复桥接，因此仍须保留 eventId、幂等，并明确 Redis 的可靠性边界。该方案增加了一次跨系统交付、故障恢复和监控成本，不建议仅为了同时使用两种 MQ 就这样设计。

## 17. 把可靠性机制放到一条链路上：各管哪一段

```mermaid
flowchart TD
    A[业务写入 MySQL] --> B[同一事务写 Outbox]
    B --> C{事件发布方案}
    C -->|轮询拉取| D[PowerJob 或定时任务]
    C -->|日志订阅| E[CDC 发布组件]
    D --> F[RabbitMQ 发布与确认]
    E --> F
    F -->|失败或结果不确定| G[发布重试与告警]
    F -->|可靠发布| H[交换机按 Key 路由到队列]
    H --> I[SCST 自动调用 Consumer]
    I --> J[业务数据库幂等事务]
    J -->|成功| K[Consumer ACK]
    J -->|失败| L[有限重试]
    L -->|耗尽| M[死信队列与补偿]
```

可靠性边界：

| 问题 | 对应机制 |
| --- | --- |
| 数据库提交但事件还没发就宕机 | 本地事务 + Outbox |
| MQ 是否接管发布消息、是否不可路由 | Publisher Confirm + Returns |
| 消费者收到了但尚未处理就宕机 | Consumer ACK / 未确认消息重新入队 |
| 消费反复失败 | 有限重试 + DLQ + 告警补偿 |
| 重复发布、重复消费 | 稳定 eventId + 业务幂等 |
| Redis Worker 宕机 | PEL + XAUTOCLAIM + XACK |

## 18. 最后如何选择

现有项目最小改动的路线是保留 SCST + RabbitMQ 的推模式消费。需要保证重要业务事件的可靠发布时，再为相应业务增加 Outbox（优先考虑复用已有 PowerJob 的轮询发布器）；消费端补充幂等、有限重试与死信处理。CDC 是 Outbox 发布器的另一种实现。Redis Stream 则可以独立承接适合拉取的异步任务，或在明确可靠性要求后作为替代消息通道，不需要为了学习这些概念而把所有组件都部署一遍。

**核心总结：推和拉决定消息由谁发起获取；Outbox 决定如何可靠地从数据库发布事件；ACK 确认处理结果；死信隔离无法处理的消息；幂等防止重复处理产生错误。它们处理的是不同层面的问题。**

## 19. 进一步查阅

以下链接提供命令和配置参考。

- [Spring Cloud Stream：Producing and Consuming Messages / Polled Consumers](https://docs.spring.io/spring-cloud-stream/reference/spring-cloud-stream/producing-and-consuming-messages.html)
- [Spring Cloud Stream RabbitMQ Binder 参考文档](https://docs.spring.io/spring-cloud-stream/docs/current/reference/html/spring-cloud-stream-binder-rabbit.html)
- [RabbitMQ：Consumer Acknowledgements and Publisher Confirms](https://www.rabbitmq.com/docs/confirms)
- [RabbitMQ：Dead Letter Exchanges](https://www.rabbitmq.com/docs/dlx)
- [Transactional Outbox / Polling Publisher](https://microservices.io/patterns/data/polling-publisher.html)
- [Transaction Log Tailing](https://microservices.io/patterns/data/transaction-log-tailing.html)
- [Debezium Outbox Event Router](https://debezium.io/documentation/reference/transformations/outbox-event-router.html)
- [Redis Streams](https://redis.io/docs/latest/develop/data-types/streams/)
- [Redis XREADGROUP](https://redis.io/docs/latest/commands/xreadgroup/)、[XACK](https://redis.io/docs/latest/commands/xack/)、[XAUTOCLAIM](https://redis.io/docs/latest/commands/xautoclaim/)
