# gRPC 通信

> **状态**：现行
> **最后核对**：2026-12-14
> **适用**：新增或排查服务间调用的后端开发读者；覆盖契约、端口、客户端 Stub、超时与身份透传。

> 本项目**服务之间不走 HTTP**，统一 gRPC（HTTP/2 + protobuf）。
> 契约在 `tj-microservice-sdk`，服务端实现在各服务的 `Grpc/` 包下。
>
> 相关：架构总览见 [`overview.md`](overview.md)，通道地址配置见 [`configuration.md`](../deployment/configuration.md)。

---

## 1. 契约与端口

- **10 个 `.proto`**：`AuthService` / `UserService` / `CourseService` / `LearningService` /
  `ExamService` / `PromotionService` / `RemarkService` / `SearchService` / `TradeService` / `AigcService`。
- **端口约定：gRPC 端口 = HTTP 端口 + 1000**（避免同机多服务抢默认 9090）。

| 服务 | HTTP | gRPC | 服务 | HTTP | gRPC |
| :--- | :--- | :--- | :--- | :--- | :--- |
| gateway | 10010 | 不启动 gRPC 服务端 | message | 10018 | 11018 |
| auth | 10011 | 11011 | pay | 10019 | 11019 |
| user | 10012 | 11012 | trade | 10020 | 11020 |
| course | 10013 | 11013 | search | 10021 | 11021 |
| data | 10014 | 不启动 gRPC 服务端 | remark | 10022 | 11022 |
| exam | 10015 | 11015 | promotion | 10023 | 11023 |
| learning | 10016 | 11016 | media | 10017 | 11017 |
| aigc | 10024 | 11024 | — | — | — |

端口由各服务自己的 `*-service.yaml` 配置（`spring.grpc.server.port`）。

> gRPC 端口通过 `tj` 命名空间的 ClusterIP Service 提供，同命名空间的服务使用服务名调用。

---

## 2. 客户端

通道名 = 目标服务名，由 `GrpcClientRegistrationAutoConfiguration` 显式绑定：

```java
@ImportGrpcClients(
    target = "user-service",
    types = UserServiceGrpc.UserServiceBlockingV2Stub.class
)
```

### 2.1 ⚠️ Stub 统一用 `*BlockingV2Stub`，异常是 **checked** 的

这是本项目最容易编译不过的一处：

| Stub | 异常类型 |
| :--- | :--- |
| `*BlockingV2Stub`（本项目） | **checked 的 `io.grpc.StatusException`** |
| `*BlockingStub`（老的） | unchecked 的 `io.grpc.StatusRuntimeException` |

所以客户端必须写成：

```java
try {
    stub.someCall(request);
} catch (StatusException | StatusRuntimeException e) {
    // 只 catch 后者会直接编译不过（未处理的受检异常）
}
```

为什么选 `BlockingV2Stub`：grpc-java 的新阻塞式 Stub，**四种 RPC 全支持**，
而老的 `*BlockingStub` 只支持 unary 与 server-streaming。
本项目 proto 全是 unary、方法签名一致，所以业务代码无需改动；
Spring gRPC 会用预注册的 `BlockingV2StubFactory` 自动匹配，**不用写 `factory` 属性**。

### 2.2 通道地址

统一在 `shared-spring.yaml` 配置，共 **12 个通道**：

```yaml
spring:
  grpc:
    client:
      channel:
        user-service:
          target: ${TJ_GRPC_USER_TARGET:static://127.0.0.1:11012}
```

| 通道 | 谁在用 |
| :--- | :--- |
| `auth-service` | 各服务取用户身份补充信息 |
| `user-service` | 用户资料 |
| `course-service` | 课程 / 目录 |
| `learning-service` | 课表 / 学习记录 |
| `exam-service` | 题目 / 考试 |
| `promotion-service` | 优惠券 |
| `remark-service` | 点赞数（`GetLikedTimes`，见 [`mq.md`](../data/mq.md) §6.2） |
| `search-service` | 课程搜索数据（上架时取 `CourseSearchDTO`） |
| `trade-service` | 订单 |
| `message-service` | `message-api` 的同步短信 `SyncSmsClient` 与站内信 `MessageGrpcClient`（含异步投递 `createInboxNoticeAsync`） |
| `pay-service` | `pay-api` 的 `PayGrpcClient`（trade 下单/退款会调它） |
| `aigc-service` | `exam-service` 主观题 AI 建议分（`AigcGrpcClient`，含内容审核与用量记账） |

**启动自检**：`GrpcChannelHealthLogger` 会打印 gRPC 服务端端口与每个通道解析到的地址；
若某通道没配地址（退回默认 `static://localhost:9090`）会打 **WARN** 并给出配置样例。

**Docker 部署**：用环境变量把地址换成容器名，例如 `TJ_GRPC_USER_TARGET=static://tj-user:11012`
（变量约定见 [`configuration.md`](../deployment/configuration.md) §4，K8s 下的实际取值见 [`common-config.yaml`](../../k8s/infra/common-config.yaml)）。

### 2.3 RPC 超时

保留 `BlockingV2Stub`。目前的 RPC 都是一次请求、一次响应，调用方通常要拿到结果才能继续。订单扣券和课程发布中的题库更新也在现有的 Seata 全局事务内，调用结果和异常会影响后续步骤及回滚。同步调用沿用这些控制流。即使调用方运行在虚拟线程上，也需要 deadline 来限制等下游响应的时间。

在 [`shared-spring.yaml`](../../docker/nacos/shared-spring.yaml) 给 12 个命名通道分别配置 `spring.grpc.client.channel.<通道名>.default.deadline`。通道名取自 `@ImportGrpcClients` 的 `target`。Spring Boot 按命名通道读取配置，每个通道的 `default.deadline` 都需要填写。

| 通道 | 默认超时 | 调整变量 |
| :--- | :--- | :--- |
| 9 个内部通道（见 §2.2） | `5s` | `TJ_GRPC_DEFAULT_DEADLINE` |
| `message-service` | `15s` | `TJ_GRPC_MESSAGE_DEADLINE` |
| `pay-service` | `15s` | `TJ_GRPC_PAY_DEADLINE` |
| `aigc-service` | `65s` | `TJ_GRPC_AIGC_DEADLINE` |

### 2.4 虚拟线程异步通知与多 RPC 并行扇出

全服务跑在 JDK 25 虚拟线程（`spring.threads.virtual.enabled: true`）上，因此客户端统一保留 `BlockingV2Stub`，不额外引入 `AsyncStub` / `FutureStub` 两套编程模型；对真正受益于异步或并发的场景，统一使用 `tj-common` 的 `AsyncTasks` + `ThreadContextSnapshot` + `virtualThreadExecutor`（自动透传 `UserContext` 与 `MDC`，且在同线程兜底执行器下安全恢复旧上下文）：

- **站内信旁路通知异步化**：
  - `MessageGrpcClient#createInboxNoticeAsync` 在虚拟线程中 best-effort 投递并消化异常；
  - `tj-remark` 点赞热路径（`LikedRecordServiceRedisImpl`）将 `getBizOwner` + `createInboxNotice` 整段丢入后台虚拟线程，保证点赞接口零同步 RPC 阻塞；
  - `tj-learning`（回答/采集笔记）与 `tj-exam`（主观题批阅）均在事务 `afterCommit` 后异步投递。
- **多服务聚合分页并行扇出**：
  - `tj-learning` 的管理端/学员端笔记分页、管理端问答分页、回复分页（3–4 路独立 RPC 并行）；
  - `tj-course` 的管理端课程分页（更新人姓名 + 报名人数 2 路并行）。

支付和同步短信可能等待第三方响应，因此给这两个通道更长的预算。以上数值用于起步，部署时可根据调用链预算和压测延迟调整。已有的预下单调用显式设置了 `withDeadlineAfter(15, SECONDS)`，这次调用优先使用自己的 15 秒。

K8s 使用 [`platform-config.yaml`](../../k8s/infra/platform-config.yaml) 中的同一份配置。更新环境时，将共享配置发布到 Nacos，然后重启调用方，让客户端用新配置创建通道。也可以在调用方环境中覆盖对应变量。

deadline 到期时，gRPC 客户端返回 `DEADLINE_EXCEEDED`。支付、扣券等写操作超时后，远端可能已经执行，按对应业务的状态查询、幂等或补偿流程处理。这里仅设置单次调用的等待上限。 [gRPC Deadline 指南](https://grpc.io/docs/guides/deadlines/)

---

## 3. 服务端

继承生成类的 `XxxServiceImplBase`（它实现了 `BindableService`）并加 Spring 的 `@Service`，
**被组件扫描到即自动绑定到 gRPC 服务端，不需要任何额外注册代码**。

可照抄的参考实现：`tj-learning/.../Grpc/LearningGrpcService.java`。

### 实现状态

SDK 的九组 RPC 均有服务端实现：Auth、User、Course、Learning、Exam、Promotion、Remark、Search、Trade。
Message 和 Pay 的契约分别放在各自的 api 模块。各入口调用业务层，协议转换留在 gRPC 类中。

收到 `UNIMPLEMENTED` 时，检查部署版本、目标端口和组件扫描；不要根据旧进度表重复补写接口。

---

## 4. ⚠️ 两个 `UserContext` 别混（本项目最隐蔽的坑之一）

| 类 | 存什么 | 谁在读它 |
| :--- | :--- | :--- |
| `tj-common` 的 `Utils.UserContext` | 只有 `Long userId` | **业务代码**与 **MyBatis 审计字段自动填充** |
| SDK 的 `Context.UserContext` | 存 `LoginUserDTO` | gRPC 透传拦截器 |

它们是**两个互相独立的 ThreadLocal**。

HTTP 的 `UserContextFilter` 与 gRPC 的 `UserRelayServerInterceptor`
已经同时写入两者、并在请求结束时同时清理。
**以后新增任何上下文边界（新协议、新消费入口）都必须两边都写**，
否则业务侧 `UserContext.getUser()` 恒为 null ——
表现是"审计字段永远填不上、按用户维度的业务逻辑全部拿不到人"，而且不报错。

---

## 5. 用户身份透传

| 通道 | 承载方式 | 格式 |
| :--- | :--- | :--- |
| HTTP（网关 → 子服务） | 请求头 `user-info` | **Base64(JSON(LoginUserDTO))** —— HTTP 头只能放 ASCII，所以要 Base64 |
| gRPC（服务 → 服务） | Metadata `user-info` | **明文 JSON** |

由 `UserRelayClientInterceptor` / `UserRelayServerInterceptor` 处理。

⚠️ **两种格式不同，别混为一谈。** 客户端（浏览器）永远不需要、也不应该自己发 `user-info`；
网关会先 `remove(USER_HEADER)` 剥掉客户端伪造的同名头，再注入可信值。

常量名统一在 `com.tjxt.tjcommon.Constants.AuthConstants`
（`AUTHORIZATION_HEADER` / `USER_HEADER` / `CLAIM_*`）。

---

## 6. 排查手册

| 现象 | 排查方向 |
| :--- | :--- |
| 编译不过："未报告的异常错误 `StatusException`" | 见 §2.1：`BlockingV2Stub` 抛的是 checked 异常，`catch` 里要带上 `StatusException` |
| 启动日志有 WARN，说某通道退回 `localhost:9090` | 该通道没在 `shared-spring.yaml` 配 `target`，或环境变量名写错 |
| gRPC 层返回 `DEADLINE_EXCEEDED` | 按通道和方法查实际 deadline，对照客户端耗时与服务端日志，定位网络、排队、数据库或第三方调用耗时（见 §2.3） |
| 调用方收到 `UNIMPLEMENTED` | 目标服务的 gRPC 服务端没实现（见 §3 的实现状态），或实现类没被组件扫描到 |
| `UserContext.getUser()` 恒为 null（且不报错） | ① 该服务没声明 `spring-boot-starter-security`（见 [`overview.md`](overview.md) §7.4）；② 新增的上下文边界只写了一个 `UserContext`（见 §4） |
| 服务在容器里连不上下游 | 容器里的 `127.0.0.1` 指容器自己；用 `TJ_GRPC_<下游>_TARGET=static://<服务名>:<端口>` 覆盖 |
| `PRECONDITION_FAILED` / 端口冲突 | 只在业务服务跑宿主机时 gRPC 端口会互相抢；gRPC 端口 = HTTP + 1000，检查是否与别的进程撞了 |
