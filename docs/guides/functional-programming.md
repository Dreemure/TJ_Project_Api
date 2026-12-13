# 函数式编程：在 Java / Spring 项目里能用到什么程度

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：后端开发读者，判断哪些校验/转换适合写成纯函数、哪些边界（过滤器、拦截器、Service 编排）保持原样；示例入口均在仓库现有代码中。

> 本文是概念+落地约定，不追求把项目改写成 Haskell，也不要求全盘改造现有代码。核心只有一句：**把副作用推到边缘，把判断和转换写成纯函数。** 只在真正合适的点上用（见 §6、§7），过滤器、拦截器、Service 编排保持原样。

## 1. 三个基本概念

### 1.1 纯函数（pure function）

同样输入永远得到同样输出，并且不改变外部世界。满足两条即纯：

- **确定性**：`f(3)` 永远是同一个值，不看时钟、不看随机数、不看数据库；
- **无副作用**：不写库、不发请求、不打日志、不改参数、不读可变全局状态。

```java
// 纯：输入 → 输出
static boolean canAccess(Long currentUserId, Long ownerUserId) {
    return currentUserId != null && Objects.equals(currentUserId, ownerUserId);
}

// 不纯：读了请求上下文（ThreadLocal），还可能抛异常
static void requireOwner(Long ownerUserId, String message) {
    if (!canAccess(UserContext.getUser(), ownerUserId)) {
        throw new BadRequestException(message);
    }
}
```

注意：第二个方法**不是**坏代码，它只是"外壳"。纯函数 `canAccess` 可以被单测、被组合、被复用；外壳负责取上下文和拒绝。分开之后，两者都更好懂。

### 1.2 副作用（side effect）

任何"和外部世界打交道"的动作：IO、网络、缓存、事务、日志、时间、随机数、全局可变状态。真实程序不可能没有副作用，函数式不是消灭它，而是**把它集中、显式化**。

### 1.3 引用透明（referential transparency）

一个表达式可以替换成它的值而不改变程序行为。`canAccess(1L, 1L)` 可以直接换成 `true`；`userService.getById(1)` 不行，因为它会查库、可能抛异常。

## 2. 不可变与数据载体

### 2.1 优先不可变

可变对象的问题不是"性能"，而是**谁都能改**：一个方法改了入参，调用方毫不知情。函数式风格里，数据尽量只读。

```java
// 可变
class OrderDTO { Long id; Integer status; }

// 不可变（record）：字段 final，天然线程安全，equals/hashCode/toString 免费
record OrderSnapshot(Long id, Integer status) {}
```

Java 16+ 的 `record` 适合：DTO、查询条件、快照、事件、多返回值。**不适合**：需要框架反射改字段的实体（MyBatis 实体别用 record）。

### 2.2 用值对象表达"状态"

```java
sealed interface PaymentResult permits Paid, Refunded, Pending {}
record Paid(String transactionId) implements PaymentResult {}
record Refunded(String reason) implements PaymentResult {}
record Pending() implements PaymentResult {}
```

配合 `switch` 模式匹配（Java 21+），编译器帮你检查分支是否穷尽，比 `if (status == 1) ... else if ...` 安全。

## 3. 函数作为值：组合优于继承

Java 的函数接口（`Function`、`Predicate`、`Supplier`、`Consumer`、`BiFunction`）就是"可传递的行为"。

```java
Predicate<LoginUserDTO> isStaff = u -> ROLE_STAFF.equals(u.getRoleName());
Predicate<LoginUserDTO> isTeacher = u -> ROLE_TEACHER.equals(u.getRoleName());
Predicate<LoginUserDTO> canManageCourse = isStaff.or(isTeacher);

if (canManageCourse.test(user)) { ... }
```

什么时候值得用：**同一段判断要在多个地方复用、或者要按配置拼装**。什么时候不值得：只有一处调用、逻辑三行——直接写 `if` 更清楚。

## 4. Stream 与 Optional 的正确姿势

### 4.1 Stream 是"转换管道"，不是"循环语法糖"

```java
// 好：输入集合 → 输出集合，无副作用
List<Long> ids = users.stream().map(User::getId).toList();

// 坏：在 stream 里写库、发消息、改外部变量
users.stream().forEach(u -> userMapper.updateById(u));   // 用 for 循环
```

判断标准：**管道里有没有 IO / 外部可变状态**。有就退回 `for`，可读性更高。

### 4.2 Optional 只用于返回值

- 用于：`Optional<User> findById(...)`，明确"可能没有"；
- 不用于：字段、方法参数、集合元素（`List<Optional<T>>`）；
- 不要 `optional.get()` 裸取，用 `orElseThrow` / `map` / `ifPresent`。

```java
return Optional.ofNullable(userMapper.selectById(id))
        .map(this::toVO)
        .orElseThrow(() -> new BadRequestException("用户不存在"));
```

### 4.3 错误处理：Java 的现实选择

函数式语言用 `Either`/`Result` 表达"成功或失败"，Java 没有原生支持。项目里的约定：

- **业务失败**：抛受控异常（`BadRequestException` 等），由全局异常处理器翻译成 R；
- **可预期的"没有"**：`Optional`；
- **不要**为了"函数式"把异常改成返回 `null` 或错误码——那会丢掉栈和语义。

## 5. Functional core, imperative shell（本项目最实用的模式）

把方法拆成两层：

```
┌─────────────────────────────┐
│ 外壳（imperative shell）      │  取上下文、查库、发请求、事务、日志、抛异常
│  ┌───────────────────────┐  │
│  │ 核心（functional core）│  │  纯判断、纯转换、纯计算
│  └───────────────────────┘  │
└─────────────────────────────┘
```

以 `OwnerGuard` 为例：

```java
// 核心：纯函数，可单测、可组合
public static boolean canAccess(Long currentUserId, Long ownerUserId) {
    return currentUserId != null && Objects.equals(currentUserId, ownerUserId);
}

// 外壳：取上下文 + 拒绝
public static void requireOwner(Long ownerUserId, String message) {
    if (!canAccess(UserContext.getUser(), ownerUserId)) {
        throw new BadRequestException(message);
    }
}
```

项目里适合这样拆的还有：

| 位置 | 纯核心 | 外壳 |
|:--|:--|:--|
| `CourseAccessGuard` | `canManage(Course 快照, 用户)` | 查库、抛异常 |
| `RefreshCookieWriter` | `buildCookie(...)` 返回 `ResponseCookie` | 写入响应 |
| `SecurityAudit` / 用户脱敏 | `mask(UserDTO)` | 打日志 |
| `PrivilegeAuthorizationManager` | `decide(rule, method, path, roleId)` | 读 Redis、写响应 |
| `RefreshRateLimiter` | key 构造、窗口计算 | 调 Redis |

## 6. 什么时候**不要**函数式

- **过滤器/拦截器/切面**：天生是副作用链（写响应、终止链、改上下文），硬套 lambda 会把顺序和短路藏起来；
- **Service 编排方法**：事务、远程调用、日志混在一起，函数式改写阅读成本大于收益；
- **为了少写 `this.` 把工具类全改 static**：static 方法无法注入、无法 mock，只适合确定性逻辑；
- **把简单 `if` 改成 `Predicate` 链**：三行能说清的事，别上抽象。

一句话：函数式是**工具**，不是目标。目标是"让纯逻辑可测、让副作用集中"。

## 7. 本项目落地建议（按风险从低到高）

1. 纯计算工具保持 `static`：`DpopUtils` 的规范串/thumbprint/ath、`JwtKeyId`、`SecurityAudit` 脱敏；
2. 判定逻辑抽纯函数：`OwnerGuard.canAccess`（已完成）、`CourseAccessGuard.canManage`；
3. 构建逻辑返回对象：`RefreshCookieWriter.buildCookie`；
4. DTO 用 `record`：查询条件、快照、内部事件；
5. 复杂状态用 `sealed interface` + `switch` 模式匹配；
6. 不要动过滤器、拦截器、Service 编排。

## 8. 参考资料

- 《Functional Programming in Java》（Venkat Subramaniam）—— 面向 Java 的入门；
- 《Domain Modeling Made Functional》（Scott Wlaschin）—— 用类型表达业务，讲"functional core"；
- 《Effective Java》第 3 版第 7 章（Lambdas and Streams）—— 什么时候不该用 Stream；
- Java 语言规范：records（JEP 395）、sealed classes（JEP 409）、pattern matching for switch（JEP 441）。
