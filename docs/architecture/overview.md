# 整体架构

> **状态**：部分过时（§1 已按 2026-12-13 根 POM 校正为 17 个顶层模块并补 `tj-aigc`；§4 未覆盖 `tj-aigc` 的服务端口与通道配置，待补）
> **最后核对**：2026-12-13
> **适用**：后端开发与运维读者，理解模块划分、请求链路与全局约定；配置项细节见 [`configuration.md`](../deployment/configuration.md)。

> 这份文档说明"代码是怎么组织的、一个请求怎么流动"。
> 配置体系见 [`configuration.md`](../deployment/configuration.md)，认证链路见 [`authentication.md`](../security/authentication.md)，
> gRPC 细节见 [`grpc.md`](grpc.md)。

---

## 架构设计与当前能力

以课程详情和学员课表为例，可以从开发、运行、排查和发布几个环节理解这套架构。

| 主题 | 要解决的问题 | 天机学堂目前怎么做 |
| --- | --- | --- |
| 服务化 | 一个需求该改哪个模块 | 课程服务维护课程和目录，交易服务处理订单，学习服务维护学员课表。API 网关统一接收外部请求，Nacos 提供配置和服务发现。按业务职责划分服务，可以把改动和验证集中在受影响的链路。[配置体系](../deployment/configuration.md) |
| 弹性 | 课程页流量突然上涨时怎么增加处理能力 | Kubernetes Deployment 管理副本，Service 把流量分到可用副本。当前清单使用固定副本数。HPA 是按负载指标自动增减副本的学习方向。[Kubernetes 部署](../deployment/kubernetes.md) |
| 可观测 | 页面变慢后怎么定位是哪一步出了问题 | 指标显示错误率和耗时趋势，链路追踪定位一次请求耗时最长的服务或调用，日志提供当时的错误详情。仓库提供可选的 Graylog 和 SkyWalking 部署清单。[观测组件清单](../../k8s/observability/kustomization.yaml) |
| 韧性 | 下游暂时不可用或消息重复到达时怎么继续处理 | Redis 读缓存失败时，课程服务可以回源查数据库，网关通过 Sentinel 限制异常流量。订单事件重复投递时，课表消费者按事件 ID 去重，避免重复修改课表。多可用区容灾是应对整组节点不可用的学习方向。[缓存策略](../data/cache.md) · [网关限流](resilience.md) · [消息幂等](../data/mq.md#15-重试死信和消费幂等) |
| 自动化 | 怎么让每次构建、检查和发布都可重复 | GitHub Actions 自动构建、测试并校验 Kubernetes 清单，部署时通过脚本应用仓库里的清单。蓝绿发布切换两套环境的流量，灰度发布先让少量流量使用新版，两种发布策略都可以留作学习练习。[CI 与 Kubernetes 验证](../deployment/ci-cd.md) |

## 1. 模块结构

根 pom 下 **17 个顶层模块**，其中 `tj-message` / `tj-pay` 是聚合模块：

```txt
tj-common                 # 通用工程（库）：R<T>、异常、MyBatis-Plus、Redisson、MQ 助手、Knife4j
tj-microservice-sdk       # 共享契约（库）：.proto + *GrpcClient + UserContext + 各服务 DTO
├── tj-gateway            # 可部署：网关（WebFlux）
├── tj-auth               # 可部署：认证
├── tj-user               # 可部署：用户
├── tj-course             # 可部署：课程
├── tj-data               # 可部署：统计
├── tj-exam               # 可部署：考试
├── tj-learning           # 可部署：学习 / 积分
├── tj-media              # 可部署：媒资
├── tj-aigc               # 可部署：AIGC / 学习助手
├── tj-message            # 聚合模块
│   ├── message-api       # 库：gRPC/同步短信客户端 + 异步短信客户端（AsyncSmsClient）
│   ├── message-domain    # 库：DTO / 常量
│   └── message-service   # 可部署：消息中心
├── tj-pay                # 聚合模块
│   ├── pay-api           # 库：PayGrpcClient + 配置
│   ├── pay-domain        # 库：常量 / DTO
│   └── pay-service       # 可部署：支付
├── tj-promotion          # 可部署：促销
├── tj-remark             # 可部署：评价 / 点赞
├── tj-search             # 可部署：搜索
└── tj-trade              # 可部署：交易
```

**合计 23 个 Maven 模块 / 15 个可部署服务。**

> ⚠️ **库模块不要放 `application.yaml`**：`message-api` / `message-domain` / `pay-api` / `pay-domain`
> 会作为 jar 被 `tj-user` / `tj-trade` 等依赖，它们自带的 `application.yaml` 会**污染消费方配置**
> （服务名、gRPC 端口等）。历史上这几个文件已被删除，**不要再加回去**；
> 部署参数统一放各自可部署服务的 Nacos 配置里。

---

## 2. 依赖方向

```txt
                    ┌──────────────────┐
                    │ tj-microservice-sdk │  ← 契约（proto + 客户端 Stub + UserContext）
                    └─────────┬────────┘
                              │ 所有业务服务都依赖它
        ┌─────────────────────┼─────────────────────┐
        ▼                     ▼                     ▼
   tj-gateway            tj-auth              业务服务（user/course/…）
        │                     │                     │
        └─────────────────────┴─────────────────────┘
                              │
                              ▼
                        ┌──────────┐
                        │ tj-common │  ← 通用能力（异常、R<T>、MyBatis 插件、MQ 助手）
                        └──────────┘
```

规则：

- **业务服务之间不直接依赖**，只通过 `tj-microservice-sdk` 的 gRPC 契约交互。
- **`tj-common` 与 `tj-microservice-sdk` 是库**，不是服务，没有端口、没有启动类。
- 它们的组件必须登记在 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`
  里才会生效 —— 库内的包**不在业务服务的组件扫描范围**（扫描根是各服务的 `com.tjxt.tjxxx`）。

---

## 3. 一次外部请求的完整链路

```
浏览器 / 客户端
   │
   ▼
[网关 tj-gateway :10010]  ← 唯一入口
   │  ① 路由：Path=/<服务名>/** + StripPrefix=1
   │  ② 白名单匹配（不验签就放行）
   │  ③ JWT 验签（RS256，公钥从 auth 的 /jwks 拉，缓存 10 分钟）
   │  ④ 路径级鉴权（读 Redis auth:privileges）
   │  ⑤ 注入 user-info = Base64(JSON(LoginUserDTO))，并剥离客户端伪造的同名头
   ▼
[业务服务 tj-xxx :1001x]  ← 容器内网，正常不对外暴露
   │  ⑥ SDK 的 UserContextFilter 解析 user-info
   │       → 填 UserContext + SecurityContext（ROLE_STAFF / ROLE_STUDENT / …）
   ▼
业务代码：UserContext.getUser() 取当前用户；需要授权时用 @PreAuthorize
```

**详细版（含每个过滤器/类的名字、Token claim 清单）见 [`authentication.md`](../security/authentication.md)。**

两条容易踩的结论：

1. **直连服务端口等价于未登录**（没有 `user-info` 头 → 下游视为匿名），所以调试也要走 10010。
2. **子服务不能只依赖这个头做安全边界** —— 它必须不可从公网直达。
   业务子服务通过集群内的 ClusterIP 暴露，浏览器的业务流量通过网关进入。

---

## 4. 服务间调用：gRPC

服务之间**不走 HTTP**，而是 gRPC（HTTP/2 + protobuf）：

- 契约在 `tj-microservice-sdk` 的 9 个 `.proto`（AuthService / UserService / CourseService /
  LearningService / ExamService / PromotionService / RemarkService / SearchService / TradeService）。
- 客户端 Stub 统一是 `*BlockingV2Stub`（详见 [`grpc.md`](grpc.md)，那里也说明了它带来的 **checked 异常** 坑）。
- 通道名 = 目标服务名，地址在 `shared-spring.yaml` 配置，共 **11 个通道**
  （auth / user / course / learning / exam / promotion / remark / search / trade / message / pay）。
- 用户身份通过 gRPC Metadata 的 `user-info` 透传（**明文 JSON**，与 HTTP 头的 Base64 格式不同）。

---

## 5. 数据流：写库 → 搜索索引

搜索索引有**两条**同步通道，它们是分工而不是二选一：

| 通道 | 触发 | 负责 |
| :--- | :--- | :--- |
| **Canal** | MySQL binlog | `course` 表的**行字段** upsert（改名、改价、换分类）。故意不含 `sold` / `teacher` |
| **MQ** | 业务动作 | "上架 / 下架 / 完结"的**动作语义**（上架要经 gRPC 补 `teacher` 等 Canal 拿不到的字段） |

细节见 [`mq.md`](../data/mq.md) §4.4 与 [`database.md`](../data/database.md)。

---

## 6. 包结构约定

各服务内部统一按这个形状组织（以 `tj-trade` 为例）：

```txt
com.tjxt.tjtrade/
├── TradeApplication.java     # 启动类（必须 public static void main，见下）
├── Controller/               # HTTP 入口
├── Service/ + Service/Impl/  # 业务层
├── Mapper/                   # MyBatis-Plus Mapper
├── Entity/ 或 Domain/        # 实体（带 @TableName）
├── Mq/                       # SCSt 消费端（@Bean Consumer<T>）
├── Handler/                  # PowerJob 处理器
├── Constants/               # 该服务专属常量（MQ 绑定名、业务枚举）
└── Grpc/                     # gRPC 服务端实现（继承生成类的 XxxServiceImplBase）
```

**gRPC 服务端不需要注册代码**：继承生成类的 `XxxServiceImplBase`（它实现了 `BindableService`）
并加 Spring 的 `@Service`，被组件扫描到即自动绑定到 gRPC 服务端。
可照抄的参考实现：`tj-learning/.../Grpc/LearningGrpcService.java`。

这些包分别对应 PO / DAO / BO / DTO / VO 里的哪个角色（本项目没有 BO 类，职责在 `Service`），以及写代码时「什么时候要事务、手动事务、幂等」，见
[layering-and-models.md](../guides/layering-and-models.md) 与 [transactions-and-idempotency.md](../guides/transactions-and-idempotency.md)。

---

## 7. 全局约定（都是踩过的坑）

### 7.1 启动类必须写 `public static void main`

**不要用 Java 25 的实例 main（`void main`）**：Spring Boot `repackage` 会报
`Unable to find main class`。

### 7.2 自动配置里的 Bean 名不能重复

同名 `@Bean` 会抛 `BeanDefinitionOverrideException` 让服务起不来
（历史上 `MvcConfig` / `Fastjson2Config` 都注册过 `fastJsonHttpMessageConverter`）。

### 7.3 库内包不在业务服务扫描范围

`tj-common` / `tj-microservice-sdk` 的组件必须登记在
`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 里才会生效。

### 7.4 每个可部署服务都要自己声明 `spring-boot-starter-security`

这不是重复引依赖，而是**硬性要求**，原因在 SDK 的两处设计上：

1. SDK 里的 security 依赖是 `<optional>true</optional>` —— Maven 的 `optional` 依赖
   **不会传递给下游**。某个服务只要自己不声明它，运行时 classpath 上**根本没有 Spring Security 的类**。
2. SDK 的 `UserContextAutoConfiguration` 带
   `@ConditionalOnClass({SecurityFilterChain.class, Filter.class})` —— classpath 上没有 Security 时
   这个自动配置**整体不加载**，于是 `UserContextFilter` 不会注册，`user-info` 头**永远不会被解析**：

   - `UserContext.getUser()` 恒为 null
   - `@PreAuthorize` / 角色判断形同虚设
   - 而且**不报错**（静默失效，最难排查）

### 7.5 动态表名默认关闭

`tj.mybatis.dynamic-table.enabled` 默认 **false**：表名按实体/注解原样使用（正常行为）。

老代码在取不到年份时会**随机**给表名加 `_2018` / `_2019`，等于所有 SQL 都查错表。
如确实按年份分表，请显式开启并给一个确定的 `default-suffix`（不再随机）：

```yaml
tj:
  mybatis:
    dynamic-table:
      enabled: true
      default-suffix: _2024
```

### 7.6 审计字段自动填充

`MyBatisAutoFillHandler`（由 `MybatisPlusConfig` 注册）会填充
`creater` / `updater` / `createTime` / `updateTime`，
用户 ID 取自 `UserContext`（未登录时不填用户字段）。
**实体字段上需要 `@TableField(fill = ...)` 才会生效。**

### 7.7 Redis 不可达时缓存降级

只要配置了 `spring.data.redis.host`（`shared-redis.yaml` 提供），`tj-common` 的 `RedissonConfig`
就会创建 `RedissonClient` → 分布式锁 `@Lock` 可用。Redisson 使用延迟初始化，
因此 Redis 暂时不可用不会阻止服务启动；首次访问 Redis 失败时，普通读缓存按未命中回源。

- `lettuce.pool.*` 需要 `commons-pool2` 才生效（缺了不报错但**静默不池化**）。
- `tj-media` 显式排除了 `spring-data-redis` / `redisson`（它不需要 Redis）。
- 普通读缓存使用 `tj-common` 的 `RedisCacheHelper`；Redis 整体故障期间所有请求都会回源，
  此时需要 Sentinel 和数据库容量限制兜底，不能把“缓存故障可降级”等同于“数据库不会被压垮”。
  缓存策略见 [`cache.md`](../data/cache.md)。

### 7.8 PowerJob 按需启用

只有显式配置了 `powerjob.worker.app-name` 的服务才会启用 Worker
（避免只引依赖、没接调度中心的服务启动报错）。

已配置的服务带 `allow-lazy-connect-server: true`，Server 未就绪也能启动（会重试）。
老的 xxl-job 配置已全部替换，**不要再引 `xxl-job-core`**。

### 7.9 老技术栈替换对照

| 老项目 | 新项目 |
| :--- | :--- |
| Feign | gRPC |
| XXL-Job | PowerJob |
| spring-amqp | Spring Cloud Stream |
| hutool-jwt | java-jwt |
| springfox | Knife4j（OpenAPI 3） |
