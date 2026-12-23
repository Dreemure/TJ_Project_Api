# Mock 与测试用例指南

> **状态**：现行
> **最后核对**：2026-12-14
> **适用**：在 `TJ_Project_Api`（17 个 Maven 模块）以及 `TJ_Project_Protal`、`TJ_Project_Admin`、`TJ_Project_Mp` 编写单元测试、架构守卫测试、Mock 桩代码与执行本地/CI 验证的开发者。

本文整理全仓现有的测试分层、后端高频 Mock 范式与踩坑点、各模块测试套件清单以及日常执行命令。所有示例与类名均来自仓库当前真实代码，不替代 JUnit / Mockito / Vitest / Playwright 官方文档。

- **前置条件**：后端需 JDK 25 与 Maven 3.9+（见根 [`pom.xml`](../../pom.xml)）；CI 脚本与前端需 Node 22.18+ / 24.12+ 与 `pnpm`。
- **最快验证**：后端 `mvn test`、文档链接检查 `node scripts/check-docs-links.mjs`、前端 `pnpm test:unit -- --run`、小程序 `pnpm run check:request`。

## 目录

- [1. 测试分层与总览](#1-测试分层与总览)
- [2. 后端核心 Mock 范式与踩坑说明](#2-后端核心-mock-范式与踩坑说明)
- [3. 全仓库测试套件清单](#3-全仓库测试套件清单)
- [4. 常用执行命令速查](#4-常用执行命令速查)

---

## 1. 测试分层与总览

仓库的自动化验证分为四层，默认流水线（`mvn test`、`pnpm test:unit`、Playwright `page.route` E2E 与 Node 校验脚本）**全部不依赖外部中间件**，可在断网与 CI 环境秒级回归：

| 层级 | 技术栈 | 范围与规模 | 外部依赖 | 执行入口 |
| --- | --- | --- | --- | --- |
| 后端单元测试 | JUnit 5 + Mockito + AssertJ + 内存 H2 | 17 个模块共 122 个 `*Test.java`（含 3 个 `@Tag("integration")` 默认排除） | 无（`integration` 标签除外） | `mvn test` |
| 契约与架构守卫 | JUnit 5 反射/XML/YAML Binder + 6 个 Node 脚本 | CQRS 边界、Mapper XML、网关双端配置、MyBatis 自动填充、跨端枚举、权限码、Flyway/DBML/Nacos 漂移 | 无 | `mvn test` + `node scripts/*.mjs` |
| 前端单测与 E2E | Vitest（`vp test`）+ `@vue/test-utils` + Playwright | Portal（12 单测 + 4 E2E）、Admin（9 单测 + 1 E2E） | 无（E2E 用 `page.route` 全量拦截） | `pnpm test:unit -- --run` / `pnpm test:e2e` |
| 小程序预览与请求检查 | UniApp H5 本地预览 Mock + Node/Vite `ssrLoadModule` | `src/preview/*` 本地演示层 + `test/run-request-check.mjs` 真实请求层检查 | 预览模式无依赖；请求检查需小程序后端 + 内建假微信服务 | `pnpm dev:h5` / `pnpm run check:request` |

### 1.1 后端单元测试的三种粒度

1. **纯 Mockito 单元测试（主力）**：直接 `new XxxServiceImpl(...)` 注入 mock 依赖，不启 Spring 容器、不连数据库，单类毫秒级完成（如 `OrderServiceImplOutboxTest`、`MediaServiceImplTest`、`UserCouponServiceImplTest`、`LikedRecordDispatchTest`）。
2. **内存 H2 + 真实 MyBatis-Plus 事务测试**：涉及并发状态抢占、条件更新、多表回滚或 SQL 往返验证时，使用 H2 内存库（`MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1`）+ `MybatisSqlSessionFactoryBuilder` + `SqlSessionTemplate` + `DataSourceTransactionManager`（如 `ExamRecordSubmissionTest`、`ExamReviewServiceTest`、`PayOutboxEventTest`、`MyBatisAutoFillInsertRoundTripTest`）。
3. **最小 Spring 上下文切片**：仅在验证自动装配、条件 Bean 或 Security 过滤器链时使用 `ApplicationContextRunner`（`RedisCacheAutoConfigurationTest`）或极小 `@SpringBootTest` 探针（`GrpcClientRegistrationTest`、`PaySecurityConfigTest`、`PayServiceDefaultSecurityChainTest`）。

> **集成测试隔离机制**：需要真实 Elasticsearch / MySQL / Nacos 的测试统一标注 `@Tag("integration")`（当前共 3 个：`MySqlAiIntegrationTest`、`CourseRepositoryTest`、`CourseServiceImplTest`）。根 [`pom.xml`](../../pom.xml) 的 `maven-surefire-plugin` 通过 `<excludedGroups>${excludedGroups}</excludedGroups>` 默认排除 `integration`；需要人工回归时用 `mvn test -DexcludedGroups=` 显式打开。

### 1.2 契约与架构守卫测试

这类测试把文档约定固化为会失败的断言，防止静默退化：

| 测试类 | 所在模块 | 守卫的不变量 |
| --- | --- | --- |
| [`CqrsConventionTest`](../../tj-course/src/test/java/com/tjxt/tjcourse/CqrsConventionTest.java) | `tj-course` | 反射扫描 `com.tjxt.tjcourse.Service`：`*CommandService` / `*QueryService` 必须继承对应标记接口；`*QueryServiceImpl` 必须带 `@Transactional(readOnly = true)`，且字段与构造器均不得依赖 `CommandService` |
| [`CourseQueryMapperXmlTest`](../../tj-course/src/test/java/com/tjxt/tjcourse/CourseQueryMapperXmlTest.java) | `tj-course` | 无数据库用 `XMLMapperBuilder` 解析 `mapper/CourseQueryMapper.xml`，断言 `selectPublishedPage`、`selectDraftPage`、`countPublishedByName`、`selectCourseStats` 与 `CourseQueryMapper` 命名空间完全匹配 |
| [`GatewaySensitivePathParityTest`](../../tj-gateway/src/test/java/com/tjxt/tjgateway/Config/GatewaySensitivePathParityTest.java) | `tj-gateway` | 用运行时 `YamlPropertySourceLoader` + `Binder` 校验 `application.yaml` 与 `docker/nacos/gateway-service.yaml` 的 `tj.auth.privilege.sensitive-paths` 逐条（含顺序）一致、无重复，并包含权限表缺少规则时仍应保护的管理端路径 |
| [`GatewayWhitelistParityTest`](../../tj-gateway/src/test/java/com/tjxt/tjgateway/Config/GatewayWhitelistParityTest.java) | `tj-gateway` | 校验双端 `tj.auth.exclude-path` 逐条一致，并反向锁死登录、注册、公开推荐、支付回调等必须公开的路径，防止误删白名单 |
| `MyBatisAutoFillRegistrationTest`（共 9 份） | `tj-auth` / `tj-course` / `tj-exam` / `tj-media` / `tj-message` / `tj-pay` / `tj-promotion` / `tj-trade` / `tj-user` | 通过 `TableInfoHelper.initTableInfo` 验证实体 `creater`（仅 `INSERT`）与 `updater`（`INSERT_UPDATE`）正确注册 `FieldFill`，防止 MySQL 报 1364 错误或将审计列写成 0。实际插入和读回数据由 `tj-common` 的 [`MyBatisAutoFillInsertRoundTripTest`](../../tj-common/src/test/java/com/tjxt/tjcommon/Autoconfigure/Mybatis/MyBatisAutoFillInsertRoundTripTest.java) 验证 |
| [`LikeBizTypeContractTest`](../../tj-remark/src/test/java/com/tjxt/tjremark/Constants/LikeBizTypeContractTest.java) | `tj-remark` | 锁死跨端字面值 `QA` / `NOTE` / `COURSE`、`NOTIFIABLE`（仅 `QA`）与 `ALL` 的边界，以及不可变集合 `contains(null)` 抛 NPE 的判空防线 |
| Outbox 结构守卫（位于 `UserCouponServiceImplTest` / `CouponServiceImplTest`） | `tj-promotion` | 通过反射断言核心写服务字段与构造器中均不包含 `StreamMqHelper`（或已下线事件的 `OutboxWriter`），从结构上杜绝绕过 Outbox 直发 MQ |

### 1.3 前端单测与 E2E（Portal & Admin）

- **单测运行器**：两个前端项目均通过 Vite+ 的 `vp test`（底层 Vitest）+ `@vue/test-utils` + `jsdom` 运行，测试统一放在 `src/__tests__/*.spec.ts`。
- **Portal 全局垫片**：`TJ_Project_Protal/src/__tests__/setup.ts` 补齐 jsdom 缺失的 `window.matchMedia`；PrimeVue 的 `Select` / `Drawer` 等组件挂载时会调用它，新增组件测试时不要绕过 `setupFiles`。
- **UnoCSS 类名静态守卫（`TJ_Project_Protal/src/__tests__/unoClasses.spec.ts`）**：
  - 解决的问题：UnoCSS 对拼错或未定义的工具类静默跳过，不会报错，只表现为样式丢失。
  - 实现方式：扫描 `src/**/*.vue` 静态 `class="..."`，剥离 HTML 注释、展开 `max-md:(a b)` 变体分组，跳过 `.scss`/`.css` 与 `<style>` 中真实定义的语义类和标记类（`group`、`peer` 等），逐个 token 调用 `createGenerator(unoConfig)` 比对无输入基线 CSS，失败时一次性输出全部 `文件:行号 → 类名`。
  - **重要禁忌**：不要在 `uno.config.ts` 中滥用 `safelist`，否则任意输入都能生成 CSS，会导致校验器自检用例失败或主用例假通过。
- **Playwright E2E**：
  - Portal（`TJ_Project_Protal/e2e/`）与 Admin（`TJ_Project_Admin/e2e/admin.spec.ts`）统一用 `page.route(...)` 拦截 `/auth`、`/course`、`/search`、`/trade`、`/data` 等接口并返回固定 JSON，断网与 CI 环境均可运行。
  - Admin 后台所有业务路由依赖登录态与权限解析，E2E 通过 `page.addInitScript` 写入可解码的假 JWT（payload 含 `roleId: 1`）到 `sessionStorage.adminToken`，使菜单/路由守卫放行；禁止写无法 base64url 解码的纯字符串，否则会被判定为无权限。
  - 环境变量 `CI=true` 时 Playwright 的 `webServer` 切换为 `pnpm run preview`（服务 `dist/`），因此 CI 跑 E2E 前必须先执行 `pnpm run build-only`。

### 1.4 小程序本地 Mock 预览模式与请求层集成检查

小程序端（`TJ_Project_Mp`）包含两套不同目标的测试/Mock 设施：

1. **H5 本地预览 Mock 模式（`src/preview/`）**：
   - 开关位于 `TJ_Project_Mp/src/preview/mode.ts`：通过条件编译 `// #ifdef H5` 且 `import.meta.env.MODE === 'h5-local'` 暴露 `isLocalH5Preview`（由 `pnpm dev:h5` 或 `pnpm build:h5` 触发，小程序端编译时恒为 `false`，零线上污染）。
   - `account.ts`、`orders.ts`、`assistant.ts` 将演示学员资料、课程报名、模拟下单/支付/取消以及 AI 助手会话存储在本地 Storage 中，供无后端联调或 UI 评审演示。
2. **请求层真实联调检查（`test/run-request-check.mjs` + `test/request-refresh.check.ts`）**：
   - **为什么不用 Vitest**：项目锁定的 `vite@5.2.8` 与 `vitest@4.1.x` 存在 `vite/module-runner` 子路径导出不兼容（`ERR_PACKAGE_PATH_NOT_EXPORTED`），因此采用纯 Node + Vite `createServer({ configFile: false })` + `ssrLoadModule` 直接加载真实的 `@/utils/request.ts`、`@/stores/user.ts`、`@/api/auth.ts`。
   - **假微信服务与最小 `uni` 适配**：脚本内置 `node:http` 假微信 `code2session` 服务（监听 `127.0.0.1:18081`，返回固定 `openid = 'mock-openid-frontend-check'`），并将 `globalThis.uni.request` 映射到 Node 原生 `fetch`，其余 `showToast` / `navigateTo` / Storage 仅做内存记录。
   - **验证前后端配合时的行为**。4 个请求同时收到 401 时，只调用一次 `POST /api/auth/refresh`，避免后端把重复刷新判成重放并吊销会话。凭证失效时清空会话，只跳转一次登录页。短暂的网络故障保留登录状态。收到 429 时显示 `Retry-After` 提示，不自动重试。
   - **事后清理**：该脚本会真实登录小程序后端并在 `tj_user.mp_account` 写入 1 条测试账号，验证完成后手动执行：

```sql
DELETE FROM tj_user.mp_account WHERE openid = 'mock-openid-frontend-check';
```

---

## 2. 后端核心 Mock 范式与踩坑说明

### 2.1 MyBatis-Plus `ServiceImpl` 的 `baseMapper` 注入与链式查询桩

`ServiceImpl<M, T>` 中的 `protected M baseMapper` 依赖 Spring 字段注入；纯单元测试通过构造器 `new XxxServiceImpl(...)` 创建实例时 `baseMapper` 为 `null`，必须使用 `ReflectionTestUtils.setField` 手动注入。

#### 写法 A：`spy` + Mock `LambdaQueryChainWrapper`（不加载表元数据）

适合只需要控制某个 `lambdaQuery()` 返回值的场景（参考 [`MediaServiceImplTest`](../../tj-media/src/test/java/com/tjxt/tjmedia/Service/Impl/MediaServiceImplTest.java)）：

```java
@BeforeEach
void setUp() {
    service = new MediaServiceImpl(mediaStorage, courseClient, learningClient, userClient, new FileAccessGuard());
    ReflectionTestUtils.setField(service, "baseMapper", mediaMapper);
}

@Test
void registerMediaWritesCurrentUserAsOwner() {
    MediaServiceImpl saveService = spy(service);
    @SuppressWarnings("unchecked")
    LambdaQueryChainWrapper<Media> chain = mock(LambdaQueryChainWrapper.class);
    // 必须用 doReturn().when(spy)，不能用 when(spy.lambdaQuery())
    doReturn(chain).when(saveService).lambdaQuery();
    when(chain.eq(any(), any())).thenReturn(chain);
    when(chain.one()).thenReturn(null);

    saveService.save(result);
    verify(mediaMapper).insert(any(Media.class));
}
```

#### 写法 B：预热 `TableInfoHelper` + 真实 `LambdaQueryChainWrapper` / `LambdaUpdateChainWrapper`

当被测代码对依赖服务调用 `depService.lambdaQuery()` 或 `depService.lambdaUpdate()` 且不想逐个桩链式中间方法（`.eq()` / `.set()` / `.in()`）时，可以只预热一次表元数据，再用 `mockMapper` 构造真实 wrapper（参考 [`UserCouponServiceImplTest`](../../tj-promotion/src/test/java/com/tjxt/tjpromotion/Service/Impl/UserCouponServiceImplTest.java) 与 [`ExamRecordSubmissionTest`](../../tj-exam/src/test/java/com/tjxt/tjxeam/Service/Impl/ExamRecordSubmissionTest.java)）：

```java
@BeforeAll
static void initMyBatisPlusTableInfo() {
    // 链式 Lambda wrapper 解析列名依赖 TableInfo 缓存，无 Spring 容器时需手动初始化一次
    TableInfoHelper.initTableInfo(
            new MapperBuilderAssistant(new MybatisConfiguration(), ""), ExchangeCode.class);
}

// 每次 lambdaQuery() 返回新实例，避免多次调用复用同一条 wrapper 造成条件累积
when(bizService.lambdaQuery()).thenAnswer(call -> new LambdaQueryChainWrapper<>(questionMapper));
when(questionMapper.selectList(any())).thenReturn(List.of(new QuestionBiz().setQuestionId(42L)));
```

#### 常见踩坑

- **踩坑 1：对 `spy` 误用 `when(spy.lambdaQuery()).thenReturn(chain)`**。`when(...)` 会先真实执行一次 `lambdaQuery()`，导致访问未初始化的 `entityClass` / `TableInfo` 报 `NullPointerException` 或 `MybatisPlusException`。对 `spy` 桩方法务必使用 `doReturn(chain).when(spy).lambdaQuery()`。
- **踩坑 2：跨调用复用同一个 `LambdaQueryChainWrapper` 实例**。`thenReturn(new LambdaQueryChainWrapper<>(mapper))` 在被测方法调两次 `lambdaQuery()` 时会累积上一次的 `WHERE` 条件，应改用 `thenAnswer(call -> new LambdaQueryChainWrapper<>(mapper))`。
- **踩坑 3：校验 `deleteById` 重载歧义**。`BaseMapper` 同时有 `deleteById(Serializable)` 与 `deleteById(T)`，verify 时需显式强转：`verify(mediaMapper).deleteById((Serializable) 1L)`。

---

### 2.2 `UserContext` 与 `SecurityContextHolder` 设置及强制清理

仓库内存在**两套不同包路径的 `UserContext`**，写测试时务必核对被测类导入的是哪一个：

| 类全限定名 | 承载数据 | 设置 / 读取 / 清理方法 | 主要使用模块 |
| --- | --- | --- | --- |
| `com.tjxt.tjcommon.Utils.UserContext` | `Long userId` | `setUser(Long)` / `getUser()` / `removeUser()` | `tj-common` 及绝大多数业务服务（`tj-course`、`tj-media`、`tj-exam`、`tj-trade`、`tj-user`、`tj-promotion`、`tj-remark`、`tj-learning`） |
| `com.tjxt.tjmicroservice.Context.UserContext` | `LoginUserDTO` | `set(LoginUserDTO)` / `get()` / `getUserId()` / `clear()` | `tj-microservice-sdk`、`tj-aigc`（静态块自动注册进 `ThreadContextSnapshot`） |

配合 Spring Security 权限/角色校验时的标准写法（参考 [`MediaServiceImplTest`](../../tj-media/src/test/java/com/tjxt/tjmedia/Service/Impl/MediaServiceImplTest.java)）：

```java
@AfterEach
void tearDown() {
    SecurityContextHolder.clearContext();
    UserContext.removeUser(); // 若被测类使用 SDK UserContext，则调用 com.tjxt.tjmicroservice.Context.UserContext.clear()
    MDC.clear();
}

private static void login(Long userId, String... roles) {
    UserContext.setUser(userId);
    List<SimpleGrantedAuthority> authorities =
            Arrays.stream(roles).map(SimpleGrantedAuthority::new).toList();
    SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(userId, null, authorities));
}
```

#### 常见踩坑

- **踩坑 1：只设不清理引发跨用例线程污染**。Surefire 在同一线程顺序执行多个测试方法；漏写 `@AfterEach` 清理会让后续“未登录返回 401”或“普通用户越权 403”用例随机读到前一个用例的 `ROLE_STAFF` 或 `userId`。
- **踩坑 2：混用两套 `UserContext`**。`tj-aigc` 的部分 gRPC 入口同时桥接两套上下文（参见 [`SubjectiveGradingServiceTest`](../../tj-aigc/src/test/java/com/tjxt/tjaigc/Service/Impl/SubjectiveGradingServiceTest.java)），断言清理时需同时检查两者的 `get()` / `getUser()` 为 `null`。

---

### 2.3 gRPC 客户端与 `BlockingV2Stub`（`StatusException` 受检异常）Mock

后端服务间同步调用全部走 Spring gRPC 的 `BlockingV2Stub` + `*GrpcClient` 包装层（详见 [`docs/architecture/grpc.md`](../architecture/grpc.md)）：

1. **测业务 Service**：直接 `mock(CourseGrpcClient.class)` / `mock(UserGrpcClient.class)` 等包装类，直接返回业务 DTO（如 `UserDTO`、`CourseSimpleInfoDTO`），无需构造 protobuf 消息。
2. **测 `*GrpcClient` 自身**：直接 `mock(XxxServiceGrpc.XxxServiceBlockingV2Stub.class)`（参考 [`MessageGrpcClientAsyncTest`](../../tj-message/message-api/src/test/java/com/tjxt/messageapi/Client/MessageGrpcClientAsyncTest.java)）：

```java
@Test
void swallowsDownstreamGrpcExceptionsSafely() throws Exception {
    MessageServiceGrpc.MessageServiceBlockingV2Stub stub =
            mock(MessageServiceGrpc.MessageServiceBlockingV2Stub.class);
    // BlockingV2Stub 抛出的是受检异常 io.grpc.StatusException
    when(stub.createInboxNotice(any(CreateInboxNoticeRequest.class)))
            .thenThrow(new StatusException(Status.UNAVAILABLE.withDescription("message-service down")));

    try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
        MessageGrpcClient client = new MessageGrpcClient(stub, vtExecutor);
        CompletableFuture<Void> future = assertDoesNotThrow(() ->
                client.createInboxNoticeAsync(10L, 0, "通知", "内容", null, null, null));
        assertDoesNotThrow(() -> future.get(5, TimeUnit.SECONDS));
        verify(stub).createInboxNotice(any(CreateInboxNoticeRequest.class));
    }
}
```

3. **测 gRPC 服务端端点（`BindableService`）**：直接构造服务端实现并传入自定义 `StreamObserver` 捕获 `onNext` / `onError`（参考 [`SubjectiveGradingServiceTest`](../../tj-aigc/src/test/java/com/tjxt/tjaigc/Service/Impl/SubjectiveGradingServiceTest.java) 对 `AigcGrpcService` 的测试，验证 `BadRequestException(429)` 被翻译为 `Status.RESOURCE_EXHAUSTED`）。
4. **测 Stub 通道装配**：参考 [`GrpcClientRegistrationTest`](../../tj-microservice-sdk/src/test/java/com/tjxt/tjmicroservice/GrpcClientRegistrationTest.java)，用极小 `@SpringBootTest` + 排除 `DataSourceAutoConfiguration`，覆盖 `spring.grpc.client.channel.<service>.target`，断言每个 Stub 拿到独立 `authority` 而非默认 `localhost:9090`。

#### 常见踩坑

- **踩坑：`StatusException` 是受检异常**。`BlockingV2Stub` 与旧版 `BlockingStub`（抛非受检 `StatusRuntimeException`）不同，stub 方法签名声明 `throws StatusException`。编写 `when(stub.xxx(...)).thenThrow(new StatusException(...))` 时测试方法必须声明 `throws Exception`，否则无法通过编译；也不要在测 `BlockingV2Stub` 时只抛 `StatusRuntimeException` 而漏测真实 `StatusException` 分支。

---

### 2.4 虚拟线程异步与并发调用测试

仓库使用 `AsyncTasks`（`tj-common`）与 `ThreadContextSnapshot` / `ThreadContextExecutor` 在虚拟线程并发执行多项任务或派发异步任务时透传 `UserContext` 和 `MDC`。测试时按验证目标选择执行器：

| 执行器选择 | 适用场景 | 参考用例 |
| --- | --- | --- |
| `Runnable::run`（或 `null` 退化） | 验证纯业务拼接、异常解包、调用方上下文不被任务内部修改破坏（零并发不确定性） | [`AsyncTasksTest`](../../tj-common/src/test/java/com/tjxt/tjcommon/Utils/AsyncTasksTest.java)、[`MessageGrpcClientAsyncTest`](../../tj-message/message-api/src/test/java/com/tjxt/messageapi/Client/MessageGrpcClientAsyncTest.java) |
| `Executors.newVirtualThreadPerTaskExecutor()`（配合 `try-with-resources`） | 验证**实际并发执行多项任务**、**虚拟线程执行**（`Thread.currentThread().isVirtual()`）、**非阻塞返回**与**跨线程上下文透传** | [`CourseQueryServiceFanOutTest`](../../tj-course/src/test/java/com/tjxt/tjcourse/Service/Impl/CourseQueryServiceFanOutTest.java)、[`NoteServiceFanOutTest`](../../tj-learning/src/test/java/com/tjxt/tjlearning/Service/Impl/NoteServiceFanOutTest.java)、[`LikedRecordAsyncNoticeTest`](../../tj-remark/src/test/java/com/tjxt/tjremark/Service/Impl/LikedRecordAsyncNoticeTest.java) |
| `Executors.newSingleThreadExecutor()` | 模拟**池化线程复用**，验证任务结束后原有上下文准确还原、不会残留到下一个任务 | [`AsyncTasksTest`](../../tj-common/src/test/java/com/tjxt/tjcommon/Utils/AsyncTasksTest.java)、[`UserContextPropagationTest`](../../tj-microservice-sdk/src/test/java/com/tjxt/tjmicroservice/Context/UserContextPropagationTest.java) |

#### 确定性验证 N 路真并发的 `CountDownLatch` 范式

不要用 `Thread.sleep` 拼耗时来猜并发——在 CI 抖动环境下极易假红。标准做法是把 `CountDownLatch(N)` 放进每个 mock stub 的 `thenAnswer` 中：只有 N 路调用**同时在飞**才能全部 `countDown` 并放行，串行执行则会确定性超时失败（参考 [`NoteServiceFanOutTest`](../../tj-learning/src/test/java/com/tjxt/tjlearning/Service/Impl/NoteServiceFanOutTest.java)）：

```java
CountDownLatch allInFlight = new CountDownLatch(2);
AtomicReference<Long> seenUser = new AtomicReference<>();
AtomicReference<String> seenRequestId = new AtomicReference<>();

when(userClient.queryUserByIds(anyCollection())).thenAnswer(inv -> {
    seenRequestId.set(MDC.get("requestId"));
    awaitParallel(allInFlight);
    return List.of(u1, u2);
});
when(tradeClient.countEnrollNumOfCourse(anyList())).thenAnswer(inv -> {
    seenUser.set(UserContext.getUser());
    awaitParallel(allInFlight);
    return Map.of(101L, 88);
});

UserContext.setUser(7L);
MDC.put("requestId", "course-page-req");
try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
    CourseQueryServiceImpl service = new CourseQueryServiceImpl(
            queryMapper, userClient, tradeClient, draftQueryService, cacheHelper, vtExecutor);
    PageDTO<CoursePageVO> page = service.queryPage(query);
    assertEquals(7L, seenUser.get());
    assertEquals("course-page-req", seenRequestId.get());
}

private static void awaitParallel(CountDownLatch latch) {
    latch.countDown();
    try {
        assertTrue(latch.await(5, TimeUnit.SECONDS), "跨服务查询未能并行启动");
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new RuntimeException(e);
    }
}
```

#### 验证异步任务不阻塞主线程的双 Latch 范式

参考 [`LikedRecordAsyncNoticeTest`](../../tj-remark/src/test/java/com/tjxt/tjremark/Service/Impl/LikedRecordAsyncNoticeTest.java)：用 `started` + `release` 两个 `CountDownLatch`，主线程调用业务方法返回后，先 `assertTrue(started.await(5, SECONDS))` 确认虚拟线程任务已启动，再断言后续步骤计数未减（证明主线程未等下游返回），最后 `release.countDown()` 放行并等待完成。

#### 常见踩坑

- **踩坑 1：忘记关闭 `ExecutorService`**。Java 25 中 `ExecutorService` 实现了 `AutoCloseable`，始终使用 `try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor())` 保证所有异步任务在块退出前收尾，避免断言完成后子线程仍访问已释放的上下文。
- **踩坑 2：忘记在 `@AfterEach` 清理 `MDC`**。`AsyncTasks` 会把主线程 `MDC` 快照带入子线程，主线程漏清 `MDC.clear()` 会跨用例污染日志追踪上下文。

---

### 2.5 Spring 事务 `TransactionSynchronizationManager` `afterCommit` 回调测试

`RedisCacheHelper.evictAfterCommit`、`ExamReviewServiceImpl`、`InteractionReplyServiceImpl`、`NoteServiceImpl`、`UserServiceImpl` 均使用同一套事务提交后回调模式：

```java
if (TransactionSynchronizationManager.isSynchronizationActive()) {
    TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
        @Override
        public void afterCommit() {
            action.run();
        }
    });
} else {
    action.run();
}
```

根据测试目的选择三种写法：

1. **验证业务是否正确调用了 `evictAfterCommit`（Mock 掉 Helper）**：无需启动事务，直接 `verify(cacheHelper).evictAfterCommit(key)`（参考 [`CouponServiceImplTest`](../../tj-promotion/src/test/java/com/tjxt/tjpromotion/Service/Impl/CouponServiceImplTest.java)、[`UserServiceImplEmailTest`](../../tj-user/src/test/java/com/tjxt/tjuser/Service/Impl/UserServiceImplEmailTest.java)）。
2. **无数据库验证“未提交前不执行、提交时才执行、回滚时不执行”**：手工激活并清理同步器：

```java
TransactionSynchronizationManager.initSynchronization();
try {
    cacheHelper.evictAfterCommit("course:101");
    // 事务未提交前，Redis 删除不应触发
    verify(redisTemplate, never()).delete(anyString());

    // 模拟事务提交：触发所有已注册回调
    for (TransactionSynchronization sync : TransactionSynchronizationManager.getSynchronizations()) {
        sync.afterCommit();
    }
    verify(redisTemplate).delete("tj:cache:v1:course:101");
} finally {
    // 必须清理！否则当前测试线程后续所有用例都会处于“同步器激活”状态
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
        TransactionSynchronizationManager.clearSynchronization();
    }
}
```

3. **用 H2 和 `TransactionTemplate` 验证事务提交与回滚**：参考 [`ExamReviewServiceTest`](../../tj-exam/src/test/java/com/tjxt/tjxeam/Service/Impl/ExamReviewServiceTest.java)，构造 `new TransactionTemplate(new DataSourceTransactionManager(dataSource))`，`transaction.execute(status -> reviewService.submitReview(...))` 正常提交时 Spring 自动执行 `afterCommit` 触发 `messageGrpcClient.createInboxNoticeAsync(...)`，异常回滚时则不会发出通知。

---

### 2.6 RabbitMQ `StreamBridge` 发布确认、Outbox 与 Redis Mock

#### 1. `StreamBridge` 发布确认（`CorrelationData`）

发送端如果使用 RabbitMQ Publisher Confirm（把 `CorrelationData` 放入消息头 `AmqpHeaders.PUBLISH_CONFIRM_CORRELATION` 并等待 `future.get(...)`），单测中**不能**只写 `when(streamBridge.send(...)).thenReturn(true)`，否则业务代码会在 `correlation.getFuture().get(...)` 上一直阻塞直到超时。正确写法是在 `thenAnswer` 中主动完成 `CorrelationData` 的 Future（参考 [`LikedRecordDispatchTest`](../../tj-remark/src/test/java/com/tjxt/tjremark/Service/Impl/LikedRecordDispatchTest.java)）：

```java
private void respondToPublish(boolean confirmed) {
    when(streamBridge.send(eq(MqConstants.Binding.LIKE_RECORD_OUT), any(Message.class)))
            .thenAnswer(invocation -> {
                Message<?> message = invocation.getArgument(1);
                var correlation = message.getHeaders()
                        .get(AmqpHeaders.PUBLISH_CONFIRM_CORRELATION, CorrelationData.class);
                correlation.getFuture().complete(new CorrelationData.Confirm(confirmed, null));
                return true;
            });
}
```

传入 `true` / `false` 即可分别验证 Broker ACK（移除 Redis 待发快照）与 Broker NACK（保留快照、抛异常且在 `finally` 释放分布式锁）。

#### 2. 事务性 Outbox 写入与幂等消费 Mock

- **写侧（Producer）**：直接 `mock(OutboxWriter.class)`，用 `InOrder` 验证“先更新业务表、再写 Outbox”，用 `ArgumentCaptor<String>` 解析 payload JSON 验证字段契约（参考 [`OrderServiceImplOutboxTest`](../../tj-trade/src/test/java/com/tjxt/tjtrade/Service/Impl/OrderServiceImplOutboxTest.java)、[`UserCouponServiceImplTest`](../../tj-promotion/src/test/java/com/tjxt/tjpromotion/Service/Impl/UserCouponServiceImplTest.java)）。
- **中继侧（Relay）**：注入固定时钟 `Clock.fixed(...)` 与 `SimpleMeterRegistry`、Logback `ListAppender`，精确断言指数退避时间、指标增量与死信错误日志（参考 [`OutboxRelayTest`](../../tj-common/src/test/java/com/tjxt/tjcommon/Autoconfigure/Outbox/OutboxRelayTest.java)）。
- **消费侧（Consumer）**：`mock(IdempotentConsumer.class)` 并用 `MessageBuilder.withPayload(dto).setHeader(OutboxStreamPublisher.EVENT_ID_HEADER, "42").build()` 构造消息，分别验证首次消费执行业务与重复投递静默跳过（参考 [`PayMessageListenerTest`](../../tj-trade/src/test/java/com/tjxt/tjtrade/Mq/PayMessageListenerTest.java)）。

#### 3. Redis Lua 脚本与 `RedisCacheHelper` Mock

- **Lua 脚本 Mock**：匹配 `StringRedisTemplate.execute(RedisScript<T>, List<String>, Object... args)` 时，注意可变参数列表的匹配数量与返回值类型必须与 `DefaultRedisScript` 声明一致（参考 [`UserCouponServiceImplTest`](../../tj-promotion/src/test/java/com/tjxt/tjpromotion/Service/Impl/UserCouponServiceImplTest.java)、[`LikedRecordAsyncNoticeTest`](../../tj-remark/src/test/java/com/tjxt/tjremark/Service/Impl/LikedRecordAsyncNoticeTest.java)）：

```java
// 1 个额外参数，脚本返回 Long
when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(0L);

// 3 个额外参数，脚本返回 String
when(redisTemplate.execute(any(RedisScript.class), anyList(),
        anyString(), anyString(), anyString())).thenReturn(String.valueOf(COUPON_ID));
```

- **业务 Service 透传 `RedisCacheHelper` 回源**（参考 [`CourseQueryServiceFanOutTest`](../../tj-course/src/test/java/com/tjxt/tjcourse/Service/Impl/CourseQueryServiceFanOutTest.java)）：

```java
when(cacheHelper.getOrLoad(
        anyString(), any(TypeReference.class), any(Duration.class), any(Duration.class), any(Supplier.class)))
        .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(4)).get());
```

- **直接测试 `RedisCacheHelper` 行为**（参考 [`RedisCacheHelperTest`](../../tj-common/src/test/java/com/tjxt/tjcommon/Cache/RedisCacheHelperTest.java)）：除 mock `StringRedisTemplate`、`ValueOperations`、`RedissonClient`、`RLock` 外，获取重建锁路径必须同时桩 `when(lock.isHeldByCurrentThread()).thenReturn(true)`，否则 `unlockQuietly` 不会调用 `lock.unlock()`；Micrometer 注册表直接传入 `new SimpleMeterRegistry()`。

---

### 2.7 Windows 环境运行 Maven 单测注意事项（JDK 25 + Mockito Inline Agent）

根 [`pom.xml`](../../pom.xml) 锁定 **Java 25**（Spring Boot 4.1.3）。JDK 21+（JEP 451）限制运行时动态加载 Java Agent，Mockito 5 默认使用 inline mock maker（ByteBuddy 自附加 Agent）以支持 mock `final` 类/方法；在 Windows 本机或容器内执行 `mvn test` 时，若未开启动态 Agent 加载参数，可能触发告警或直接导致 Mockito 初始化失败（详见 [`docs/deployment/runtime-tuning.md`](../deployment/runtime-tuning.md) §7.2）：

```powershell
# 在当前 PowerShell 会话设置 JVM 参数，确保 JDK 25 上 Mockito inline agent 正常工作
$env:JDK_JAVA_OPTIONS = "-XX:+EnableDynamicAgentLoading -Djdk.attach.allowAttachSelf=true"
mvn test
```

Windows PowerShell 5.1 额外注意事项：

1. **命令串联**：PowerShell 5.1 不支持 `&&` / `||`，串联命令使用 `;` 并按需检查 `$LASTEXITCODE`。
2. **空属性值传参**：显式关闭 `excludedGroups` 运行集成测试时，`-DexcludedGroups=` 在 PowerShell 中需加引号防止参数被截断：
   ```powershell
   mvn test "-DexcludedGroups=" -pl tj-search -am
   ```
3. **控制台编码**：测试 `@DisplayName` 与断言信息包含中文，若终端出现乱码可先执行 `chcp 65001` 或配置 `[Console]::OutputEncoding = [System.Text.Encoding]::UTF8`。
4. **容器化 JDK 25 验证**：使用仓库内置脚本 `.\docker\scripts\mvn-graalvm.ps1` 时，脚本已固定注入 `JDK_JAVA_OPTIONS=-XX:+EnableDynamicAgentLoading -Djdk.attach.allowAttachSelf=true`，无需手工设置。

---

## 3. 全仓库测试套件清单

### 3.1 后端 17 个 Maven 模块（共 122 个 `*Test.java`）

| 模块 | 文件数 | 核心测试类 | 验证的业务与架构不变量 |
| --- | ---: | --- | --- |
| `tj-common` | 20 | `AsyncTasksTest`、`RedisCacheHelperTest`、`RedisCacheAutoConfigurationTest`、`OutboxWriterTest`、`OutboxRelayTest`、`IdempotentConsumerTest`、`ProcessedEventCleanerTest`、`MyBatisAutoFillInsertRoundTripTest`、`MqConfigTest`、`MqTracePropagationTest`、`TraceContextFilterTest`、`TraceContextTest`、`SensitiveFieldCryptoTest`、`SecurityAuditTest`、`AuditAlertListenerTest`、`PublicTlsCertificateMonitorTest`、`CookieBuilderTest`、`DpopUtilsTest`、`RequestSignUtilsTest`、`WebUtilsTest` | 虚拟线程任务上下文透传与异常解包；缓存防击穿/空值墓碑/字段加密/禁用直通；Outbox 写入/退避中继/消费去重/清理；MyBatis 自动填充 H2 真实 INSERT 往返；MQ Trace 透传；字段加解密、DPoP/请求签名与证书到期监控 |
| `tj-microservice-sdk` | 4 | `GrpcClientRegistrationTest`、`UserContextPropagationTest`、`UserContextFilterTest`、`RequestIdServerInterceptorTest` | `@ImportGrpcClients(target=...)` 独立通道地址绑定；SDK `UserContext` 跨线程传递与清理；HTTP/gRPC 上下文过滤器与 `requestId` 拦截器 |
| `tj-gateway` | 13 | `GatewaySensitivePathParityTest`、`GatewayWhitelistParityTest`、`DefaultExcludePathTest`、`ExcludePathMatcherTest`、`DpopFilterTest`、`DpopFilterJtiTtlTest`、`JwksPublicKeyProviderTest`、`JwtTokenVerifierTest`、`PrivilegeAuthorizationManagerTest`、`PrivilegeRuleMatcherTest`、`SignEnableConditionTest`、`RequestIdRelayFilterTest`、`SecurityHeadersWebFilterTest` | 本地与 Nacos 敏感路径及白名单逐条一致；DPoP 防重放与 JTI TTL；JWKS 公钥拉取与 JWT 验签；权限规则匹配与授权决策；安全响应头与请求 ID 中继 |
| `tj-auth` | 23 | `AccountServiceImplLoginTest`、`SpringSecurityAuthenticationTest`、`PhoneUserDetailsServiceTest`、`LegacyPasswordEncoderTest`、`AuthenticationAuditAlignmentTest`、`LoginAttemptGuardTest`、`LoginRateLimitFilterTest`、`RefreshRateLimiterTest`、`RefreshRateLimitFilterTest`、`DpopProofServiceTest`、`JwtIssuerReuseTest`、`JwtKeyIdTest`、`RefreshCookieWriterTest`、`JwkControllerTest`、`SecurityAuditLogControllerTest`、`SecurityAuditLogWriterTest`、`SecurityAuditSanitizerTest`、`SecurityAuditLogCleanerTest`、`ClientErrorLogControllerTest`、`ClientErrorLogServiceImplTest`、`ClientErrorLogMetricsTest`、`ClientErrorLogCleanerTest`、`MyBatisAutoFillRegistrationTest` | 登录/刷新限流与锁定防护；Spring Security 认证链与审计对齐；JWT 签发/`kid`/JWKS/Refresh Cookie；DPoP 证明校验；安全审计日志脱敏与留存清理；前端错误上报限流/指标/清理；实体自动填充注册 |
| `tj-user` | 7 | `UserServiceImplEmailTest`、`UserServiceImplPasswordTest`、`UserServiceImplRehashTest`、`PasswordEncoderConfigTest`、`UserControllerAccessTest`、`UserMaskTest`、`MyBatisAutoFillRegistrationTest` | 邮箱绑定与解绑（显式置空列 + 提交后清缓存）；密码修改与旧哈希无缝升级（rehash）；接口权限守卫与敏感信息脱敏；实体自动填充注册 |
| `tj-course` | 8 | `CqrsConventionTest`、`CourseQueryMapperXmlTest`、`CourseQueryServiceFanOutTest`、`CourseOptimisticLockTest`、`CourseViewFlushJobTest`、`CourseViewFlushServiceTest`、`CourseAccessGuardTest`、`MyBatisAutoFillRegistrationTest` | CQRS 读写边界守卫；读侧 Mapper XML 契约；课程分页使用多个虚拟线程并发查询；草稿并发编辑乐观锁；浏览量聚合刷库任务；课程权限守卫；实体自动填充注册 |
| `tj-trade` | 6 | `OrderServiceImplOutboxTest`、`OrderServiceImplPayCloseRaceTest`、`RefundApplyServiceImplTest`、`PayMessageListenerTest`、`OwnerGuardTest`、`MyBatisAutoFillRegistrationTest` | 订单取消/超时/免费报名先改状态再写 Outbox；支付成功与超时关单并发竞态；退款申请校验；支付/退款 MQ 消费幂等去重；订单归属守卫；实体自动填充注册 |
| `tj-pay` | 7 | `PayOrderStateTest`、`PayOutboxEventTest`、`NotifyServiceImplIdempotencyTest`、`RefundOrderServiceImplIdempotencyTest`、`PaySecurityConfigTest`、`PayServiceDefaultSecurityChainTest`、`MyBatisAutoFillRegistrationTest` | 支付单状态机与 H2 事务写 Outbox；渠道回调与退款单幂等防重；支付服务 Web 安全链放行回归；实体自动填充注册 |
| `tj-promotion` | 4 | `CouponServiceImplTest`、`UserCouponServiceImplTest`、`PromotionMqHandlerTest`、`MyBatisAutoFillRegistrationTest` | 发券状态流转、缓存写入与提交后清缓存；Lua 校验领券/兑换码写 `coupon.receive` Outbox、唯一键重复投递幂等；禁止依赖 `StreamMqHelper` 结构守卫；MQ 消费与自动填充注册 |
| `tj-learning` | 3 | `NoteServiceFanOutTest`、`PointsRecordServiceTest`、`LessonChangeListenerTest` | 管理端 4 路与学员端 3 路笔记分页用虚拟线程并发查询；积分记录写入与上限；课表变更 MQ 监听处理 |
| `tj-exam` | 4 | `ExamRecordSubmissionTest`、`ExamRecordGradingTest`、`ExamReviewServiceTest`、`MyBatisAutoFillRegistrationTest` | H2 并发交卷竞态与明细失败回滚；客观题/主观题评分；教师并发抢占批阅、事务后通知学员、AI 建议分夹紧；实体自动填充注册 |
| `tj-remark` | 4 | `LikeBizTypeContractTest`、`RedisConstantsTest`、`LikedRecordDispatchTest`、`LikedRecordAsyncNoticeTest` | 跨端点赞业务类型契约与 Redis Key 规范；`StreamBridge` 发布确认（ACK 删快照 / NACK 保快照并放锁）；点赞后虚拟线程异步查归属并发站内信 |
| `tj-media` | 7 | `MediaServiceImplTest`、`FileServiceImplTest`、`MediaControllerAccessTest`、`FileAccessGuardTest`、`AliMediaStorageTest`、`PlayUrlUtilsTest`、`MyBatisAutoFillRegistrationTest` | 媒资/文件归属写入与删除权限校验（含课程引用拦截）；OSS/VOD 存储封装与播放地址签名；实体自动填充注册 |
| `tj-message` | 2 | `MessageGrpcClientAsyncTest`（`message-api`）、`MyBatisAutoFillRegistrationTest`（`message-service`） | 站内信 gRPC 客户端虚拟线程异步投递、上下文透传、`StatusException` 异常吞吐与同步退化；实体自动填充注册 |
| `tj-data` | 1 | `BoardDayCacheTest` | 数据看板日维度 `BoardDay` JSON 缓存序列化保留未统计 `null` 与零值 `0` 区分及客单价计算 |
| `tj-search` | 2 | `CourseRepositoryTest`（`@Tag("integration")`）、`CourseServiceImplTest`（`@Tag("integration")`） | ES 课程索引写入与搜索集成验证（需真实 ES / MySQL / Nacos，默认由 Surefire 排除） |
| `tj-aigc` | 7 | `SubjectiveGradingServiceTest`、`SessionSecurityTest`、`AiContentGuardTest`、`ModelClientTest`、`SessionPersistenceTest`、`ApplicationSmokeTest`、`MySqlAiIntegrationTest`（`@Tag("integration")`） | 主观题 AI 批阅 JSON 解析、分数夹紧、PII 脱敏与 gRPC 错误映射；跨用户会话隔离与知识库员工权限拦截；内容安全守卫与模型客户端；MySQL 会话集成测试 |

### 3.2 前端与小程序测试套件

| 仓库 | 类型 | 核心文件 | 验证的不变量 |
| --- | --- | --- | --- |
| `TJ_Project_Protal` | Vitest 单测（12 + 1 垫片） | `setup.ts`、`unoClasses.spec.ts`、`routing.spec.ts`、`pageSeo.spec.ts`、`usePageSeo.spec.ts`、`seoFiles.spec.ts`、`layouts.spec.ts`、`session-sync.spec.ts`、`sanitizeHtml.spec.ts`、`aigc.spec.ts`、`primevueLicense.spec.ts`、`vueHooksPlus.spec.ts`、`App.spec.ts` | UnoCSS 静态类名有效性；路由重定向与 404 顺序；页面 canonical/robots/JSON-LD 与 `robots.txt`/`sitemap.xml`；多标签页会话同步；HTML XSS 清洗；AI 助手逻辑；PrimeVue 环境垫片与布局外壳 |
| `TJ_Project_Protal` | Playwright E2E（4） | `e2e/smoke.spec.ts`、`e2e/assistant.spec.ts`、`e2e/portal-enhancements.spec.ts`、`e2e/vue.spec.ts` | 登录、搜索、课程加购/下单参数、AI 流式回复与登录回跳、无限加载/重试/骨架屏/响应式（前 3 份均 `page.route` 全量 Mock） |
| `TJ_Project_Admin` | Vitest 单测（9） | `permission.spec.ts`、`menu.spec.ts`、`build-routes.spec.ts`、`tabs-router.spec.ts`、`sanitizeHtml.spec.ts`、`aigc.spec.ts`、`use-user-page.spec.ts`、`datetime.spec.ts`、`format.spec.ts` | JWT `roleId`/`perm` 解析容错与菜单/子路由权限裁剪；首页重定向与 404 路由的匹配顺序；多页签同步；XSS 清洗；AIGC 与通用格式化工具 |
| `TJ_Project_Admin` | Playwright E2E（1） | `e2e/admin.spec.ts` | 未登录跳转登录页、图形验证码校验与键盘登录、新标签页会话恢复、可解码假 JWT 挂载主布局与今日数据降级保留、未知地址显示 404 |
| `TJ_Project_Mp` | H5 预览 Mock（4） | `src/preview/mode.ts`、`account.ts`、`orders.ts`、`assistant.ts` | 仅 `H5` + `h5-local` 模式生效的本地 Storage 演示学员、课程、下单/支付与 AI 会话 |
| `TJ_Project_Mp` | 请求层检查（2） | `test/run-request-check.mjs`、`test/request-refresh.check.ts` | 内建假微信服务 + 真打小程序后端，验证并发收到 401 时共用一次刷新请求、会话失效后登出、网络异常时保留登录态，以及 429 限流提示 |

---

## 4. 常用执行命令速查

### 4.1 后端 Maven 测试命令（在 `TJ_Project_Api` 根目录执行）

```powershell
# Windows JDK 25 推荐先设置 Mockito inline agent 参数
$env:JDK_JAVA_OPTIONS = "-XX:+EnableDynamicAgentLoading -Djdk.attach.allowAttachSelf=true"

# 1. 全量单元测试（默认排除 @Tag("integration")，与 CI 一致）
mvn -B -ntp test

# 2. 只编译全仓源码（含注解处理器），不跑测试
mvn -B -ntp -DskipTests clean compile

# 3. 按模块运行单测（连同上游依赖编译）
mvn -pl tj-course,tj-gateway,tj-remark -am test

# 4. 运行单个测试类或单个测试方法
mvn -pl tj-media -Dtest=MediaServiceImplTest test
mvn -pl tj-remark -Dtest=LikedRecordDispatchTest#removesSnapshotAfterBrokerConfirmation test

# 5. 显式开启 @Tag("integration") 集成测试（需先启动 ES / MySQL / Nacos）
mvn -pl tj-search -am "-DexcludedGroups=" test
```

### 4.2 6 个 Node CI 校验脚本（在 `TJ_Project_Api` 根目录执行）

以下脚本均对应 [`.github/workflows/ci.yaml`](../../.github/workflows/ci.yaml) 中的自动化检查步骤：

| 脚本命令 | 检查失败时的行为 | 检查内容 |
| --- | --- | --- |
| `node scripts/check-permission-codes.mjs` | CI 失败 | 校验 `@PreAuthorize` 权限码在 `db/schema.sql` 权限种子中全部存在 |
| `node scripts/generate-flyway-baselines.mjs --check` | CI 失败 | 校验 Flyway V1 基线脚本与 `db/schema.sql` 一致 |
| `node scripts/check-docs-drift.mjs --model-only` | 表结构有差异时 CI 失败 | 比对 `db/schema.sql` 与 `db/ER/*.dbml` 中的表结构。省略 `--model-only` 时也会比对实现与 OpenAPI 文档。使用 `--report-only` 时，发现差异只输出报告 |
| `node scripts/check-docs-links.mjs` | CI 失败 | 校验全仓 Markdown 相对路径链接与页内锚点零断链 |
| `node scripts/generate-nacos-configmap.mjs --check` | CI 失败 | 校验 `docker/nacos/` 与 `k8s/infra/nacos-config-source.yaml` 一致 |
| `node scripts/check-config-drift.mjs` | 默认报告差异，加 `--strict` 时有未列入白名单的差异就以失败状态退出 | 逐项比对各模块本地 `application.yaml` 与 Nacos 的配置键 |

### 4.3 Portal / Admin / MP 常用命令

```powershell
# ===== TJ_Project_Protal 与 TJ_Project_Admin（在对应仓库根目录执行） =====
pnpm test:unit -- --run                                 # 单测（非 watch 模式，CI 同款）
pnpm run type-check                                     # 全量 TypeScript 类型检查（含 vitest）
pnpm run check                                          # lint + format 检查
pnpm exec playwright install chromium                   # 首次本地跑 E2E 前安装浏览器
pnpm test:e2e --project=chromium                        # 仅跑 Chromium E2E（CI 同款）
pnpm test:e2e e2e/smoke.spec.ts --project=chromium      # 门户只跑基本端到端测试（加 --headed 显示浏览器窗口）
pnpm run build-only                                     # CI=true 跑 E2E 前必须先构建 dist/

# ===== TJ_Project_Mp（在 TJ_Project_Mp 根目录执行） =====
pnpm dev:h5                                             # 启动 H5 本地 Mock 预览模式（--mode h5-local）
pnpm run type-check                                     # vue-tsc 类型检查
pnpm run lint                                           # ESLint 检查
pnpm run check:request                                  # 运行请求层真实集成检查（等价于 node test/run-request-check.mjs）
```

> 运行 `pnpm run check:request` 前，需先按 `TJ_Project_Mp/test/request-refresh.check.ts` 顶部说明启动小程序服务端，并配置 `WX_CODE2SESSION_URL=http://127.0.0.1:18081/jscode2session` 及较小的限流阈值（如 `RATE_LIMIT_READ_PER_MINUTE=12`）。

---

## 相关文档

- [开发约定索引](README.md)
- [API 文档与注释规范](documentation.md)
- [轻量级 CQRS 架构](../architecture/cqrs.md)
- [gRPC 通道与错误映射](../architecture/grpc.md)
- [事务性 Outbox 与消费幂等](../data/outbox.md)
- [Redis 缓存策略](../data/cache.md)
- [CI 与 Kubernetes 验证](../deployment/ci-cd.md)
- [JVM 调优与容器化 Maven](../deployment/runtime-tuning.md)
