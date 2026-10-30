# gRPC 通信

> 本项目**服务之间不走 HTTP**，统一 gRPC（HTTP/2 + protobuf）。
> 契约在 `tj-microservice-sdk`，服务端实现在各服务的 `Grpc/` 包下。
>
> 相关：架构总览见 [`architecture.md`](architecture.md)，通道地址配置见 [`configuration.md`](configuration.md)。

---

## 1. 契约与端口

- **9 个 `.proto`**：`AuthService` / `UserService` / `CourseService` / `LearningService` /
  `ExamService` / `PromotionService` / `RemarkService` / `SearchService` / `TradeService`。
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

端口由各服务自己的 `*-service.yaml` 配置（`spring.grpc.server.port`）。

> ⚠️ 本仓库的 `docker-compose.yaml` **没有 publish 任何 gRPC 端口** ——
> 容器里的业务服务只在 `tj-spring` 网络内互访。
> 所以"本机 11011-11023 被占用导致启动失败"只会在**业务服务跑在宿主机**时出现。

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

统一在 `shared-spring.yaml` 配置，共 **11 个通道**：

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
| `remark-service` | 点赞数（`GetLikedTimes`，见 `mq.md` §6.2） |
| `search-service` | 课程搜索数据（上架时取 `CourseSearchDTO`） |
| `trade-service` | 订单 |
| `message-service` | `message-api` 的**同步**短信客户端 `SyncSmsClient`（异步短信走 MQ） |
| `pay-service` | `pay-api` 的 `PayGrpcClient`（trade 下单/退款会调它） |

**启动自检**：`GrpcChannelHealthLogger` 会打印 gRPC 服务端端口与每个通道解析到的地址；
若某通道没配地址（退回默认 `static://localhost:9090`）会打 **WARN** 并给出配置样例。

**Docker 部署**：用环境变量把地址换成容器名，例如 `TJ_GRPC_USER_TARGET=static://tj-user:11012`
（完整变量清单见 [`local-development.md`](local-development.md) §5）。

---

## 3. 服务端

继承生成类的 `XxxServiceImplBase`（它实现了 `BindableService`）并加 Spring 的 `@Service`，
**被组件扫描到即自动绑定到 gRPC 服务端，不需要任何额外注册代码**。

可照抄的参考实现：`tj-learning/.../Grpc/LearningGrpcService.java`。

### 当前实现进度（按 RPC 数）

| 档位 | 服务 | 说明 |
| :--- | :--- | :--- |
| **已真实实现** | `AuthService`(2) / `CourseService`(9) / `LearningService`(3) / `ExamService`(6) / `MessageService`(1) | 都转调已有业务层，不重复实现业务逻辑 |
| **只有骨架** | `UserService`(5) | `tj-user` 模块的 gRPC 骨架对这 5 个 RPC 统一返回 `UNIMPLEMENTED`；业务层就绪后注入 Service、替换方法体即可（`@RequiredArgsConstructor` 已加） |
| **未实现** | `PromotionService` / `RemarkService` / `SearchService` / `TradeService` | 对应模块的 gRPC 服务端尚未补齐，调用方会收到生成类的默认 `UNIMPLEMENTED` |

> 注意：上表说的是 **gRPC 服务端**的实现进度。
> 这些模块的**业务代码**（HTTP Controller / Service / Mapper）都已经实现，
> 见各服务模块；`remark` 侧已有 `RemarkService.GetLikedTimes`。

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
| 调用方收到 `UNIMPLEMENTED` | 目标服务的 gRPC 服务端没实现（见 §3 的进度表），或实现类没被组件扫描到 |
| `UserContext.getUser()` 恒为 null（且不报错） | ① 该服务没声明 `spring-boot-starter-security`（见 `architecture.md` §7.4）；② 新增的上下文边界只写了一个 `UserContext`（见 §4） |
| 服务在容器里连不上下游 | 容器里的 `127.0.0.1` 指容器自己；用 `TJ_GRPC_<下游>_TARGET=static://<服务名>:<端口>` 覆盖 |
| `PRECONDITION_FAILED` / 端口冲突 | 只在业务服务跑宿主机时 gRPC 端口会互相抢；gRPC 端口 = HTTP + 1000，检查是否与别的进程撞了 |
