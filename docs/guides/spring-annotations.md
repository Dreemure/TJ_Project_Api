# 天机学堂 Spring 注解速查

> **状态**：现行
> **最后核对**：2026-12-24
> **适用**：阅读或改动后端代码的开发者，按场景快速定位注解含义；每个注解给出仓库内实际入口，不替代框架官方文档。

按阅读后端代码时遇到的场景整理，覆盖 Spring Boot、Spring Framework，以及项目用到的 Web、Security、MQ、gRPC 和参数校验。每节给出实际代码入口。遇到同名注解时，先看文件开头的 `import`，它决定这个注解由哪个框架解释。

## 1. 启动、Bean 与依赖注入

| 注解 | 读到时怎么理解 |
| --- | --- |
| `@SpringBootApplication` | 应用启动配置，组合了 `@SpringBootConfiguration`、`@EnableAutoConfiguration` 和组件扫描。默认从启动类所在包向下扫描。 |
| `@SpringBootConfiguration`、`@EnableAutoConfiguration` | 前者标记 Spring Boot 的主配置类，后者按依赖、配置和现有 Bean 启用自动配置。项目的 gRPC 测试会单独声明二者，搭建范围更小的应用上下文。 |
| `@Component`、`@Service`、`@Repository` | 把类交给组件扫描注册。三者分别表达通用组件、业务服务、数据访问组件。 |
| `@Configuration`、`@Bean` | 配置类负责组织 Bean 定义。Spring 调用 `@Bean` 方法，把返回对象交给容器管理，并从容器解析方法参数。Bean 名默认是方法名。 |
| `@Autowired`、`@Qualifier`、`@Primary` | `@Autowired` 注入依赖，通常按类型匹配。多个候选存在时，`@Qualifier` 可以指定候选，`@Primary` 给未指定候选的单值注入提供默认偏好。类只有一个构造器时，通常可以省略 `@Autowired`。 |
| `@Resource` | Jakarta 的注入注解。项目里有 `@Resource(name = "virtualThreadExecutor")`，表示按名称注入指定执行器。 |
| `@Value` | 把单个配置值或表达式结果注入到字段、构造器参数等位置。看到 `${key:default}` 时，冒号后是缺省值。 |
| `@Import`、`@Order` | `@Import` 显式引入配置或组件。`@Order` 给支持排序的扩展指定优先级，数值越小越靠前。 |

[课程服务启动类](../../tj-course/src/main/java/com/tjxt/tjcourse/CourseApplication.java) · [gRPC 注册测试](../../tj-microservice-sdk/src/test/java/com/tjxt/tjmicroservice/GrpcClientRegistrationTest.java) · [MQ 配置中的 Bean 与 Qualifier](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Mq/MqConfig.java)

## 2. 自动配置与 YAML 属性

| 注解 | 读到时怎么理解 |
| --- | --- |
| `@AutoConfiguration` | 公共模块提供自动配置。阅读时可以在模块的 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` 找注册入口。 |
| `@ConditionalOnClass`、`@ConditionalOnMissingClass` | 看类路径里是否有指定的类。常用于按依赖启用某项集成。 |
| `@ConditionalOnBean`、`@ConditionalOnMissingBean` | 看容器中是否已经有匹配的 Bean。后者常用于提供可被业务模块替换的默认实现。 |
| `@ConditionalOnProperty` | 看指定配置项是否满足条件。读时一起看 `havingValue` 和 `matchIfMissing`，确认配置项没写时会走哪一边。 |
| `@ConditionalOnWebApplication` | 按应用类型启用配置，例如 `SERVLET` 适用于 Servlet Web 应用。 |
| `@ConfigurationProperties`、`@EnableConfigurationProperties` | 前者声明配置前缀，把一组属性绑定到 Java 对象。后者把指定的属性类注册为 Bean，让业务可以注入它。 |
| `@NestedConfigurationProperty` | 给配置元数据生成器标记嵌套属性对象，便于 IDE 展示子属性。 |
| `@EnableDiscoveryClient` | 启用 Spring Cloud 服务发现相关注册。实际使用哪个注册中心，继续看依赖与配置。 |

### 全局自动配置如何登记

学习助手的 [`AigcApplication.main`](../../tj-aigc/src/main/java/com/tjxt/tjaigc/AigcApplication.java) 调用 `SpringApplication.run(AigcApplication.class, args)` 启动应用。启动类用 `@EnableConfigurationProperties(AiProperties.class)` 显式注册 [`AiProperties`](../../tj-aigc/src/main/java/com/tjxt/tjaigc/Config/AiProperties.java)，绑定 `tj.ai.*`。要看 Spring Boot 如何找到公共模块里的配置类，可以从 `@SpringBootApplication` 开启的两种机制入手。

- **组件扫描**默认只扫启动类所在的 `com.tjxt.tjaigc` 包及其子包，扫不到同级的 `com.tjxt.tjcommon`。
- **自动配置**由 `@EnableAutoConfiguration` 开启。[`tj-aigc`](../../tj-aigc/pom.xml) 通过 [`tj-microservice-sdk`](../../tj-microservice-sdk/pom.xml) 引入 `tj-common`，Spring Boot 就能从运行时类路径（ClassPath）读取公共模块的自动配置清单，无需扩大扫描范围。

新增公共配置时，在 [`tj-common/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`](../../tj-common/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports) 中每行写一个配置类的全限定名，大小写与源码一致。以下两行登记的都是标有 `@Configuration` 的类。

```text
com.tjxt.tjcommon.Autoconfigure.Mq.MqConfig
com.tjxt.tjcommon.Autoconfigure.Redisson.RedissonConfig
```

**清单只列出候选类。** “全局”指各服务复用同一套配置代码。每个服务启动时独立判断条件，单例 Bean 只在各自的 Spring 容器内共享。

- [`RedissonConfig`](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Redisson/RedissonConfig.java) 要求类路径中有 `RedissonClient` 和 `Config`，且显式配置了 `spring.data.redis.host`。`@EnableConfigurationProperties` 注册 `RedisConnectionProperties`，`@ConfigurationProperties` 将 `spring.data.redis.*` 绑定到这个对象。容器中缺少 `RedissonClient` 时，Spring 将该对象传给 `@Bean` 方法 `redissonClient(props)`，把返回的客户端注册为 Bean。
- [`MqConfig`](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Mq/MqConfig.java) 要求类路径中有 `StreamBridge` 和 `MessageConverter`。容器中缺少 `StreamMqHelper` 时，Spring 调用 `streamMqHelper(...)`，按类型注入 `StreamBridge`，再用 `@Qualifier("virtualThreadExecutor")` 选中 [`VirtualThreadConfig` 提供的执行器](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/VirtualThread/VirtualThreadConfig.java)。注册好的 `StreamMqHelper` 由 Spring 注入[课程服务的构造器](../../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseCommandServiceImpl.java)。

配置值放在哪里、如何通过 Nacos 下发，见[本地 YAML、Nacos 与 Spring Boot 自动配置](../deployment/configuration.md)。

## 3. HTTP 接口、异常和参数校验

| 注解 | 读到时怎么理解 |
| --- | --- |
| `@RestController` | 把类注册为 HTTP 控制器，返回值通常序列化到响应体。 |
| `@RequestMapping` | 声明请求映射。类上的路径通常是公共前缀，和方法上的路径一起组成接口地址。 |
| `@GetMapping`、`@PostMapping`、`@PutMapping`、`@DeleteMapping` | 分别把方法映射到 GET、POST、PUT、DELETE 请求。 |
| `@PathVariable`、`@RequestParam` | 前者取 URL 路径模板里的值，例如 `/course/{id}` 的 `id`。后者取查询参数或表单参数。 |
| `@RequestBody`、`@CookieValue` | 前者从 HTTP 请求体反序列化出参数，后者从请求 Cookie 取值。 |
| `@DateTimeFormat` | 指定日期时间的字符串转换格式，常用于查询参数等 Spring 参数绑定。JSON 请求体的格式由消息转换器负责。 |
| `@RestControllerAdvice`、`@ExceptionHandler`、`@ResponseStatus` | 前者提供控制器的共享处理逻辑，`@ExceptionHandler` 声明处理哪类异常，`@ResponseStatus` 声明 HTTP 响应状态。 |
| `@Valid`、`@Validated` | `@Valid` 是 Jakarta Validation 的级联校验标记，常和 `@RequestBody` 搭配。`@Validated` 是 Spring 的校验入口标记，支持校验分组，也可用于启用 Bean 的方法校验。 |
| `@NotNull`、`@NotEmpty`、`@NotBlank` | 分别要求值非空、字符串或集合等有内容、字符串至少有一个非空白字符。 |
| `@Min`、`@Max`、`@Positive`、`@Size`、`@Pattern`、`@Email`、`@Future` | 分别约束数值上下界、正数、长度或元素数量、正则格式、邮箱格式、未来时间。必填约束通常需要和格式约束一起看。 |

[课程控制器](../../tj-course/src/main/java/com/tjxt/tjcourse/Controller/CourseController.java) · [登录接口的 Cookie 绑定](../../tj-auth/src/main/java/com/tjxt/tjauth/Controller/AccountController.java) · [公共异常处理](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Mvc/Advice/CommonExceptionAdvice.java)

## 4. 鉴权、事务、异步与定时任务

| 注解 | 读到时怎么理解 |
| --- | --- |
| `@EnableWebSecurity`、`@EnableWebFluxSecurity` | 分别启用 Servlet 和 WebFlux 的 Spring Security 配置。网关用 WebFlux 版。 |
| `@EnableMethodSecurity`、`@PreAuthorize` | 前者开启方法级鉴权，后者在方法执行前检查权限表达式。 |
| `@AuthenticationPrincipal` | 把当前认证对象的 principal 注入控制器参数。 |
| `@Transactional` | 声明事务边界。默认遇到运行时异常或 `Error` 回滚，显式配置可以改变规则。课表消费就是在同一个事务里登记事件 ID 并增加课程。 |
| `@EnableAsync`、`@Async` | 开启异步方法支持，把方法调用交给执行器。`@Async("执行器名")` 可以指定执行器。日志 MDC 能否跨线程传递，取决于执行器有没有复制上下文。 |
| `@EnableScheduling`、`@Scheduled` | 前者开启调度，后者声明触发条件。`fixedDelay` 从上次执行结束计时，`fixedRate` 按固定周期触发，`cron` 用表达式指定时间。 |
| `@EventListener` | 把方法注册为 Spring 应用事件监听器。课程浏览量组件监听 `ApplicationReadyEvent`。 |
| `@EnableAspectJAutoProxy`、`@Aspect`、`@Before`、`@Around` | Spring 开启切面代理，AspectJ 注解用于声明切面和通知。`@Before` 在目标方法前运行，`@Around` 包住整个调用，可以决定何时继续执行。 |
| `@PostConstruct`、`@PreDestroy` | Jakarta 生命周期注解，分别用于依赖注入后的初始化和容器销毁 Bean 前的清理。 |

常见的代理模式下，`@Transactional`、`@Async` 或方法鉴权需要经过 Spring 代理。同一个对象里用 `this` 直接调另一个方法时，要留意注解是否实际生效。

[网关安全配置](../../tj-gateway/src/main/java/com/tjxt/tjgateway/Config/GatewaySecurityConfig.java) · [课表事务](../../tj-learning/src/main/java/com/tjxt/tjlearning/Service/Impl/LearningLessonServiceImpl.java) · [异步执行器配置](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/VirtualThread/VirtualThreadConfig.java) · [课程浏览量组件](../../tj-course/src/main/java/com/tjxt/tjcourse/Utils/CourseViewCounter.java)

## 5. MQ、gRPC、运维与测试

| 注解 | 读到时怎么理解 |
| --- | --- |
| `@GlobalChannelInterceptor` | Spring Integration 按 `patterns` 把拦截器应用到匹配的消息通道。项目用 `*-in-*` 匹配消费端输入通道，在同步分派前从消息头取 `requestId` 写入 MDC，分派结束后清理。 |
| 消费函数上的 `@Bean` | Spring 注册返回的 `Consumer<T>`，SCSt 根据 `spring.cloud.function.definition` 选中该 Bean，再通过输入绑定连接到消息中间件。例如 `listenLessonPay` 对应 `listenLessonPay-in-0`。 |
| `@ImportGrpcClients` | Spring gRPC 按配置注册可注入的客户端 Stub，继续看 `target` 来确认使用哪个命名通道。 |
| `@GlobalClientInterceptor`、`@GlobalServerInterceptor` | 将 gRPC 拦截器应用到全局客户端或服务端，用于传递请求上下文等。 |
| `@Endpoint`、`@ReadOperation` | Actuator 的自定义端点和读取操作。能否通过 HTTP 访问还取决于端点暴露配置。 |
| `@SpringBootTest` | 用 Spring Boot 启动测试应用上下文，常用于验证配置装配和组件之间的协作。 |

[MQ 拦截器](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Mq/MqConfig.java) · [课表消费函数](../../tj-learning/src/main/java/com/tjxt/tjlearning/Mq/LessonChangeListener.java) · [MQ 绑定说明](../data/mq.md) · [gRPC 注册配置](../../tj-microservice-sdk/src/main/java/com/tjxt/tjmicroservice/AutoConfiguration/GrpcClientRegistrationAutoConfiguration.java) · [TLS 检查端点](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Security/PublicTlsCertificateEndpoint.java)

## 6. 空值契约：`@NullMarked` 与 `@Nullable`（JSpecify，**不是** Spring Boot 注解）

| 注解 | 读到时怎么理解 |
| --- | --- |
| `@NullMarked` | JSpecify（`org.jspecify.annotations`）的**作用域级**声明，打在包、类或模块上：该范围内未注解的类型默认**不可为 null**。 |
| `@Nullable` | JSpecify 的例外标记：显式说明该处**可以为 null**。 |
| `@NullUnmarked` | 把子范围恢复成“没有空值约定”，让工具不做默认非空检查。 |

注意：这三个注解**不属于 Spring Boot，也不属于 Spring Framework**，而是 JSpecify 的独立规范。Spring Framework 6.2+/7 在框架 API 上大量使用它，所以实现 Spring 接口时才会在自己的代码里看到它。

常见提示：**“未注解的方法重写注解为 @NullMarked 的方法”**（javac 的 `-Xlint:nullness` 或 IDE 检查）：

- 父类/接口的方法位于 `@NullMarked` 作用域内，参数与返回值默认非空；
- 你的重写方法没有注解、也没被 `@NullMarked` 覆盖，编译器无法确认两边契约一致，于是提示。

处理方式：

1. 引入 `org.jspecify:jspecify:1.0.0`，在包级 `package-info.java` 标 `@NullMarked`，可空处补 `@Nullable`；
2. 或 Maven 编译器参数加 `-Xlint:-nullness` 关掉该类提示；
3. 或直接忽略——它是 warning，不影响编译和运行。

[网关 DPoP 过滤器](../../tj-gateway/src/main/java/com/tjxt/tjgateway/Auth/DpopFilter.java)（实现 `WebFilter`，重写 `filter` 时会遇到这类提示）

搜索某个注解的实际用法，可以在 API 仓库根目录执行：

```powershell
rg -n '@(Transactional|Async|GlobalChannelInterceptor)\b' -g '*.java'
```
