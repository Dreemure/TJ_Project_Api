# Spring Cloud Stream 与 RabbitMQ 绑定关系

> 基于 `learning-service.yaml` 和 `LearningPointsConsumer` 的学习笔记。本文从消息实际经过的路径出发，再回头理解配置，不要求先记住框架中的所有术语。
>
> 说明：原来的 MD 文档未能找到，因此本文是根据本次讨论、已上传的 YAML 和提供的 Java 消费者源码重新整理的版本。发送端的 `StreamBridge` 代码为教学示例，未核对生产者源码；实际框架版本及全局配置未核实。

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
执行 Lambda 中的 Service 业务逻辑
    ↓
默认 AUTO 确认模式下，正常处理结束后由框架发送 ACK
```

核心理解：**生产者通过绑定发送消息，绑定配置提供交换机和 Key；交换机通过 Key 找到匹配的队列；消费者通过监听队列获得消息。**

生产者与消费者没有固定的一对一关系。它们通过交换机、路由键及队列的绑定规则联系起来。

## 2. 生产者：通过绑定发送消息

以用户发表回复为例，假设生产者写的是：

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

如果用 Spring AMQP 表达类似的发送行为，大致就是：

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

注意：积分已经写入数据库、但 ACK 尚未成功发送时，如果消息重新投递，可能再次增加积分。因此 ACK 不等于绝对只消费一次，仍需业务幂等性。这里只解释风险，不表示已经确认项目存在这一缺陷。

原 YAML 没有显式声明确认模式；如果其他配置没有覆盖，通常使用 AUTO。实际部署配置尚未核实。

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

按照原 YAML 注释，支付和退款消息来自交易服务，点赞变化消息来自互动服务。本文件只有对应消费者配置，没有它们的生产者配置；其具体处理逻辑未提供，因此不推测。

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
