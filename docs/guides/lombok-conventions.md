# 天机学堂 Lombok 注解约定

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：编写或修改 `tj-*` 模块实体、DTO/VO、查询参数的后端开发读者；只讲 Lombok 注解的选用与边界，不含完整代码风格规范。

本文规定本仓库 Java 模块里 Lombok 注解的选用与边界，覆盖 `@Data`、`@Getter`/`@Setter`、`@EqualsAndHashCode`，以及和它们一起出现的 `@ToString`、构造器与 `@Accessors`。适用范围：`tj-*` 模块的实体、DTO、VO 和查询参数；纯工具类不在此列。

前置条件：Lombok 由 Spring Boot 4.1.3 父 POM 管理版本（[pom.xml:5-9](../../pom.xml)），各模块以 `optional` 依赖引入（[tj-auth/pom.xml:52-56](../../tj-auth/pom.xml)），注解处理在根 POM 的 `maven-compiler-plugin` 中注册（[pom.xml:134-156](../../pom.xml)）。仓库没有 `lombok.config`，因此没有全局开关兜底，约定要靠逐类声明。

验证命令：

```powershell
mvn -pl tj-auth -am -DskipTests compile
rg -n "@Data|@Getter|@Setter|@EqualsAndHashCode" --glob "*.java"
```

## 1. 速览：每个注解生成什么

| 注解 | 生成什么 | 主要用途 |
| --- | --- | --- |
| `@Getter` / `@Setter` | 每个字段的 `getX()` / `setX()`；`boolean` 生成 `isX()` | 只想要访问器，或只想放开单个字段 |
| `@ToString` | `toString()`，默认拼接全部非静态字段 | 日志、调试输出 |
| `@EqualsAndHashCode` | `equals()` + `hashCode()`，默认按全部非静态字段 | 对象作为 `HashMap`/`HashSet` 元素、去重、判等 |
| `@Data` | 以上四个 + `@RequiredArgsConstructor` 的合集 | DTO/VO/实体的默认省事写法 |
| `@NoArgsConstructor` | 无参构造 | MyBatis-Plus 反射、Jackson 反序列化、框架实例化 |
| `@AllArgsConstructor` | 全参构造 | 与 `@Builder` 搭配、测试构造 |
| `@RequiredArgsConstructor` | 只含 `final` 和 `@NonNull` 字段的构造器；没有这类字段时退化为无参构造 | 构造器注入 |
| `@Builder` | 链式构造器 API | 字段多、构造参数易错位 |
| `@Accessors(chain = true)` | `setX()` 返回 `this` | 链式赋值 |
| `@Setter(AccessLevel.NONE)` | 抑制某个字段的 setter | 只读字段 |
| `@ToString.Exclude` / `@EqualsAndHashCode.Exclude` | 把字段排除在对应方法外 | 敏感字段、循环引用、可变审计字段 |

依赖关系要记牢：`@Data` 已经包含 `@Getter`、`@Setter`、`@ToString`、`@EqualsAndHashCode`，再叠加这四个是冗余的；`@Data` 不包含 `@NoArgsConstructor` 和 `@AllArgsConstructor`，需要时单独写。

## 2. 项目里的三种标准写法

### 2.1 MyBatis-Plus 实体

```java
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("role")
@NoArgsConstructor
public class Role implements Serializable {
    // ...
}
```

入口：[Role.java:23-27](../../tj-auth/src/main/java/com/tjxt/tjauth/Entity/Role.java)。全仓 79 个 `Entity` 文件中有 62 个是这套组合；`callSuper = false` 是显式声明，避免 Lombok 在继承场景给出默认行为告警。

需要全参构造或 Builder 时，把构造器写全；`@Data` 的 `@RequiredArgsConstructor` 会被显式构造器顶掉，所以要自己补无参构造，否则 MyBatis-Plus 实例化会失败：

```java
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("course_catalogue_draft")
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CourseCatalogueDraft implements Serializable {
    // ...
}
```

入口：[CourseCatalogueDraft.java:14-21](../../tj-course/src/main/java/com/tjxt/tjcourse/Entity/CourseCatalogueDraft.java)。

### 2.2 查询参数与普通 DTO

```java
@Data
@Accessors(chain = true)
@Schema(description = "分页请求参数")
public class PageQuery {
    // ...
}
```

入口：[PageQuery.java:15-17](../../tj-common/src/main/java/com/tjxt/tjcommon/Model/Response/PageQuery.java)。DTO/VO 默认 `@Data` 即可；分页这类会被业务代码链式赋值的地方加 `@Accessors(chain = true)`。

### 2.3 当前规模

截至 2026-12-13：全仓 1119 个 Java 文件（其中 `src/main` 下 1004 个）共 343 处 `@Data`，84 处 `@Accessors(chain = true)`，17 处 `@Builder`。这些数字用于判断改动面，不作为规则依据。

## 3. 选择规则

| 场景 | 写法 | 原因 |
| --- | --- | --- |
| 普通 DTO、VO、查询参数 | `@Data` | 字段即数据，访问器、相等性都由字段决定 |
| MyBatis-Plus 实体 | `@Data` + `@EqualsAndHashCode(callSuper = false)` + `@NoArgsConstructor` + `@TableName` | 框架需要无参构造；父类字段不参与相等性 |
| 需要 Builder 的类 | `@Data` + `@AllArgsConstructor` + `@NoArgsConstructor` + `@Builder` | `@Builder` 依赖全参构造，`@Data` 的构造器被顶掉后要补无参构造 |
| 不可变对象 | `@Getter` + `private final` 字段，不配 `@Setter` | `final` 字段不生成 setter，但 `@Data` 仍会生成其余方法 |
| 只放开单个字段的写权限 | 类 `@Getter`，字段 `@Setter` | 粒度最小 |
| 需要自己定义相等性 | 手写 `equals/hashCode`，或 `@EqualsAndHashCode(of = "id")` | 业务主键 ≠ 全字段 |
| `record` | 不加 `@Data` | record 自带访问器、`equals`、`hashCode`，叠加没有意义 |
| 日志类 | `@Slf4j`，不要再用 `@Data` 补日志 | 职责单一 |

## 4. 常见坑

### 4.1 `@Data` 的 equals/hashCode 按可变字段计算

```java
User u = new User(1L, "张三");
Map<User, String> map = new HashMap<>();
map.put(u, "值");
u.setName("李四");     // hashCode 变了
map.get(u);            // null：对象留在旧桶里
```

对象一旦放进哈希集合，就不要改参与哈希的字段。实体如果确实要“按主键判等”，用 `@EqualsAndHashCode(of = "id")`，而不是依赖全字段版本。

### 4.2 继承时 `callSuper` 决定父类字段是否参与

`@Data` 默认 `@EqualsAndHashCode(callSuper = false)`：父类字段不参与 `equals/hashCode`，两个“看起来不同”的对象可能被判相等。项目实体直接声明 `callSuper = false`，是为了把假设写出来；有真实继承层级时，要么 `callSuper = true`，要么父子都显式声明并写测试。

### 4.3 构造器：`@Data` 只生成“必需参数”构造器

- 没有 `final`/`@NonNull` 字段时，`@Data` 等价于生成无参构造；
- 有 `final`/`@NonNull` 字段时，生成带这些参数的构造器，**普通字段不参与**；
- 类里只要有一个显式构造器，Lombok 就不再生成构造器；
- `@Builder` 需要全参构造：只写 `@Builder` 不写 `@AllArgsConstructor`，Builder 无法工作；
- 需要默认值时用 `@Builder.Default`，否则 Builder 会把字段置为 `null`/`0`。

### 4.4 全字段 setter 与不可变、审计字段

`@Data` 给每个非 `final` 字段生成 setter，等于全字段可变。只读字段可以：

```java
@Setter(AccessLevel.NONE)
private LocalDateTime createTime;
```

或者 `private final` + 构造器赋值。不要把“框架回填用”的审计字段暴露成公开 setter，否则业务代码可以随意改创建时间。

### 4.5 `@ToString` 会打印敏感字段和触发递归

默认 `toString()` 拼接所有非静态字段，于是：

- 密码、token、手机号、密钥会被打进日志；
- 双向关联（A 引用 B、B 引用 A）会无限递归，最终 `StackOverflowError`。

处理：敏感字段 `@ToString.Exclude`；父子关系 `@ToString.Exclude` 或 `@ToString(callSuper = true)` 配合手写。日志脱敏在输出侧再做一层，不依赖注解。

### 4.6 `record` 不要叠加 `@Data`

record 的组件自带访问器、`equals/hashCode` 和 `toString`。给 record 加 `@Data` 除了冗余，还容易让人误以为可以 `set`。需要额外方法时直接在 record 里写。

### 4.7 链式 setter 改变了方法签名

`@Accessors(chain = true)` 让 `setX()` 返回 `this`，不再返回 `void`。Jackson、MyBatis-Plus 和大多数反射工具只关心“有没有 setX”，不关心返回类型，因此可以正常工作；但：

- 覆写父类 setter 时，返回类型必须一致；
- 与手写 `void setX()` 混在同一类里会编译冲突；
- 对 `final` 字段不会生成 setter。

### 4.8 注解处理器与 IDE

Lombok 已在根 POM 的 `maven-compiler-plugin` 里注册；新增模块要复制 `optional` 依赖。IntelliJ 需要开启 Annotation Processing，否则 IDE 里会标红、但 `mvn compile` 正常——以 Maven 编译结果为准。

## 5. 提交前检查清单

- 新增实体是否同时具备 `@EqualsAndHashCode(callSuper = false)`、`@NoArgsConstructor`、`@TableName`；
- 是否在 `HashSet`/`HashMap` 中修改过参与哈希的字段；
- 是否有 `final`/`@NonNull` 字段被 `@Data` 的构造器带走，导致反序列化失败；
- `@Builder` 是否配套 `@AllArgsConstructor`，默认值是否用了 `@Builder.Default`；
- `toString()` 是否包含密码、token、密钥等敏感字段；
- 覆盖对方是否依赖 `void` 的 setter 签名（链式 setter 会改返回类型）。

## 6. 相关文档

- 注解的读法：[Spring 注解速查](spring-annotations.md)
- 文档与注释规范：[API 文档与注释规范](documentation.md)
- 字段与表结构：[数据库](../data/database.md)
