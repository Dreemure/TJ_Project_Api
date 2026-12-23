# 分层与模型约定：PO、DAO、BO、DTO、VO 在本项目的落点

> **状态**：现行
> **最后核对**：2026-12-18
> **适用**：阅读或修改 `tj-*` 后端模块的开发者。回答「这个类算什么」「新代码该放哪」「为什么没有 BO」时先看本文；事务、回滚与幂等见 [transactions-and-idempotency.md](transactions-and-idempotency.md)。

## 0. 直接回答

- **BO 被 Service 取代了吗？** 本项目**没有 BO 这个类，也没有 `Bo` 包**（全仓 `*BO` / `*Bo` 类 0 个）。BO 的职责——业务规则、聚合、状态流转——写在 `Service` 接口与 `ServiceImpl` 的方法里；`Entity` 只映射表（字段 + getter/setter），不承担业务方法。所以「BO 的活儿在 Service 层」成立；更准确的说法是 **BO 这个类型在本项目不存在，而不是有一个叫 Service 的类顶替了 BO**。
- **VO 是返回给前端的吗？** 是。`Model/Vo/` 的对象只从 Controller 出口返回（单个、列表或 `PageDTO<...VO>`），不传给 Mapper、不当 Entity 用。全仓 Controller 没有直接返回 `Entity` 的写法。
- **PO / DAO 在本项目叫什么？** PO = `Entity`（`@TableName` + MyBatis-Plus）；DAO = `Mapper`（`extends BaseMapper<Entity>`）。

## 1. 六个角色的对照

| 通用叫法 | 是什么 | 本项目落点 | 实例（`tj-trade`） | 出现在 Controller？ |
| --- | --- | --- | --- | --- |
| **PO**（Persistent Object） | 数据库表的一行 | `Entity/`，MyBatis-Plus `@TableName` + `@TableId` | [`Entity/Order.java`](../../tj-trade/src/main/java/com/tjxt/tjtrade/Entity/Order.java) 的 `@TableName`（:30，表名带反引号 `` `order` ``） | 否 |
| **DAO**（Data Access Object） | 持久层访问入口 / CRUD | `Mapper/`，`extends BaseMapper<Entity>`，复杂 SQL 走 XML 或注解 | `OrderMapper`（联表结果可直接映射成 VO） | 否 |
| **BO**（Business Object） | 业务规则、领域模型 | **没有独立类型**：规则和编排写在 `Service` 接口 + `ServiceImpl`，中间结果用局部变量 / 已有 DTO | `OrderServiceImpl.placeOrder`（:120） | 否 |
| **DTO**（Data Transfer Object） | 跨层、跨进程传数据 | `Model/Dto/`；gRPC 用 `tj-microservice-sdk` 的 proto 生成类；MQ payload 也是 DTO（如 `PayResultDTO`、`OrderBasicDTO`、`UserCouponDTO`） | `PlaceOrderDTO`（HTTP 入参）、`PayResultDTO`（MQ） | 只用作入参 |
| **VO**（View Object） | 适配页面展示的输出 | `Model/Vo/`；分页为 `PageDTO<XxxVO>` | `OrderPageVO`、`PlaceOrderResultVO`、`OrderVO` | 是（出口） |
| **POJO** | 普通 Java 对象的泛称 | 上面全部都是 POJO；Lombok `@Data` / `@Builder` / `@Accessors(chain = true)` | 同上 | — |

> 只有 `Entity` / `Dto` / `Vo` 是包名里的写法，大小写在各模块并不完全统一，但含义固定：**Entity = 表，Dto = 入参/传输，Vo = 出参**。

## 2. 一次请求的真实走向

```text
POST /trade/.../placeOrder   body: PlaceOrderDTO            ← DTO：HTTP 入参（@Validated @RequestBody）
  OrderController.placeOrder(PlaceOrderDTO)
     └─ 返回 PlaceOrderResultVO                               ← VO：HTTP 出参
          └─ OrderServiceImpl.placeOrder(PlaceOrderDTO)      ← 业务规则全在这一层
               查可售课程 → 算价 → 用券（gRPC 调 promotion）→ 写 Order / OrderDetail（Entity）
               → 同事务写 outbox（order.pay 事件）

GET  /trade/.../page        参数: OrderPageQuery             ← 查询参数对象（放 Model/Dto）
  OrderController.queryMyOrderPage(OrderPageQuery)
     └─ 返回 PageDTO<OrderPageVO>                             ← VO：HTTP 出参
```

- **Controller** 只做：路由绑定、`@Validated` / `@RequestBody`、`@PreAuthorize`、调 Service、把结果原样返回。不写业务分支。
- **Service** 接收 DTO / VO / 查询参数，内部用 `Entity` + `Mapper` 读写，把 Entity 组装成 VO 返回。
- **组装方式**：Lombok `@Builder` 或 setter 手工拼（全仓 `BeanUtils.copyProperties` 只有 1 处，基本不用，避免同名字段悄悄串值）。
- **全仓统计（2026-12-18，`tj-*` 主代码）**：`*Dto` 114 个、`*Vo` 95 个、`Entity/` 下为普通类名（不带 `Entity` 后缀，如 `Order`、`Course`、`PayOrder`），`*BO` 0 个。

## 3. 为什么没有 BO，什么时候才值得加

现状是「**贫血模型 + Service 承担规则**」：

- `Entity` 只映射表（有 `@TableName`、审计字段、逻辑删除，没有业务方法）；
- 校验、算价、状态机、事务边界、编排都在 `ServiceImpl`；
- 没有聚合根、值对象、仓储接口这类 DDD 概念，不要硬套。

这个取舍换来更少的转换层和更短的跳转链，对当前规模够用。**出现下面的信号时才考虑引入 BO / Domain 对象**（放在该服务自己的包下，如 `Domain/`）：

1. 同一段规则在 ≥ 2 个入口（HTTP / gRPC / MQ）或 Service 中被复制——例如算价、优惠分摊、退款金额；
2. 多个调用位置都要用同一套状态变更规则，可以把规则放在维护状态的对象里；
3. 一批字段总是成组出现并参与计算，`Entity` 被当成计算草稿纸。

做法：先把规则抽成纯函数（见 [functional-programming.md](functional-programming.md)），还不够再建类；不要先建 BO 再找用途。

## 4. 常见误用（对照检查）

| 误用 | 应该怎么做 |
| --- | --- |
| Controller 里写 if 业务分支 | 放 `ServiceImpl`，Controller 只转发 |
| 直接返回 Entity 给前端 | 转 VO：Entity 含表结构、逻辑删除、密码/手机号密文等字段 |
| VO 传进 Mapper / 当查询条件 | 查询用 Query 对象 / DTO / `LambdaQueryWrapper` |
| MQ 的 payload 用 VO | MQ 一律用 DTO（如 `PayResultDTO`、`OrderBasicDTO`） |
| 每张表配齐 Entity + BO + DTO + VO 四件套 | 只为真正跨层的地方建 DTO / VO |
| 把 `@Transactional` 当 Service 标配 | 只在需要的地方加，判据见 [transactions-and-idempotency.md](transactions-and-idempotency.md) |
| 用 VO/DTO 当 gRPC 契约 | gRPC 的入出参是 `tj-microservice-sdk` 里 proto 生成的类，不是 VO |

## 5. 新代码放哪（速查）

| 要写的东西 | 位置 |
| --- | --- |
| 表映射类 | `Entity/`（类名同表，如 `Order`、`PayOrder`） |
| SQL / 联表查询 | `Mapper/`（或 `resources/mapper/*.xml`），联表结果可直接映射成 VO |
| 业务规则、事务边界、状态机 | `Service/` + `Service/Impl/` |
| HTTP 入参 | `Model/Dto/`（加 `@Validated` 校验） |
| HTTP 出参 | `Model/Vo/`（分页统一 `PageDTO<XxxVO>`） |
| MQ 消费者 | `Mq/`（`Consumer<Message<DTO>>`）；promotion 的消费者在 `Handler/PromotionMqHandler` |
| 定时任务 / 处理器 | `Handler/` |
| gRPC 服务端实现 | `Grpc/`（proto 定义在 `tj-microservice-sdk`） |

## 6. 相关文档

- [overview.md](../architecture/overview.md) §6 包结构约定、§3 请求链路
- [lombok-conventions.md](lombok-conventions.md)：Entity / DTO / VO 的 Lombok 注解怎么选
- [transactions-and-idempotency.md](transactions-and-idempotency.md)：什么时候要事务、手动事务、幂等
- [outbox.md](../data/outbox.md)：outbox、重试、死信与消费幂等
- [testing-and-mock.md](testing-and-mock.md)：测试分层与 Mock 范式
