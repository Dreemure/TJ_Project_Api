# 轻量级 CQRS 约定

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：后端开发读者，规划模块读侧拆分与迁移；目前仅课程服务落地，其余模块按第 6 节清单推进。

> **定位**：这是 **CQS（命令/查询职责分离）+ 专用查询 SQL**，不是完整 CQRS——
> 同库、同事务、无事件溯源、无独立读模型。目标只有一个：
> **读侧 SQL 可控，写侧不被查询组装的噪声污染。**

---

## 0. 现状（先说清楚范围）

**只有 `course-service` 一个模块完成了落地**，其余模块仍是"查询写在 `ServiceImpl` 里"。

| 模块 | 独立 QueryService | 专用 QueryMapper | 状态 |
| :--- | :--- | :--- | :--- |
| course | ✅ Course / CourseDraft | ✅ 2 个 + XML | **已落地（本文档的样板）** |
| trade / pay / learning / user / exam / message / promotion / remark / media / search / aigc / auth / data / gateway | ❌ | 多数只有实体 Mapper 的 XML | 未迁移 |

> ⚠️ 容易误判：很多模块有 `Model/Query/*PageQuery`（`OrderPageQuery`、`NotePageQuery`…），
> 那**只是查询参数对象**（多数 `extends PageQuery`），不代表用了 CQRS。
> 真正的标志是「有没有独立的 `QueryService` + `QueryMapper`」。

---

## 1. 两个职责

- **CommandService**：事务边界、状态变化、版本校验、副作用（缓存失效、发 MQ）。接口 `extends CommandService` 标记。
- **QueryService**：只读。使用专用 `QueryMapper` + XML，直接映射查询行模型，不调用写服务、不在查询中写库。接口 `extends QueryService` 标记。

实现类命名固定：

```
Service/Impl/CourseCommandServiceImpl implements CourseCommandService
Service/Impl/CourseQueryServiceImpl   implements CourseQueryService
```

---

## 2. 约定有强制保障（本次新增）

以前这些约定只写在文档里，没有编译期或测试期保障。现在由两个测试把关：

### `CqrsConventionTest`（反射扫包）

- `*CommandService` 接口必须 `extends com.tjxt.tjcommon.Cqrs.CommandService`
- `*QueryService` 接口必须 `extends com.tjxt.tjcommon.Cqrs.QueryService`
- `*QueryServiceImpl` 必须实现 `QueryService`，且类或方法上必须有 `@Transactional(readOnly = true)`
- `*QueryServiceImpl` 的字段与构造器参数**不得**是 `CommandService` 类型（查询侧依赖写侧 = 退化开始）

### `CourseQueryMapperXmlTest`（MyBatis 解析，不需要数据库）

- XML 能被 `XMLMapperBuilder` 解析
- `selectPublishedPage` / `selectDraftPage` / `countPublishedByName` 三个语句存在，且 namespace 与接口一致

它拦住的是"改 XML 改错 id/namespace，上线后第一次点分页才 500"这类问题。

---

## 3. 命令侧：写入口独立

- `CourseCommandServiceImpl` 承接课程删除：版本校验 → 删除草稿 → 失效缓存 → 发 `COURSE_DELETE_OUT`。
- `ICourseService.delete` **已移除**：兼容入口不再暴露写方法，避免有人把它当写模型用。
- `ICourseService.checkName` 标记 `@Deprecated`，指向 `CourseQueryService#checkName`。

> 为什么不在 `CourseServiceImpl` 里注入 `CourseCommandService` 做转发：
> `CourseDraftCommandService` 的实现依赖 `ICourseService`，反向注入会形成 Spring 循环依赖。

---

## 4. 读侧：允许降级，允许短缓存

课程分页需要补充两个跨服务字段：更新人姓名（user）、报名人数（trade）。规则：

1. **降级优先**：`user` / `trade` 调用失败时，列表照常返回，只是缺少附加字段；日志记 WARN。
   分页接口的可用性**不得**依赖另外两个服务。
2. **短 TTL 缓存**：按「本页涉及的 id 集合」缓存补充结果——姓名 60s、报名人数 30s。
3. **降级结果缓存 5s**：避免一次故障被缓存成"长时间没数据"。
4. **缓存故障回源**：`RedisCacheHelper` 抛错时直接查 gRPC，不把缓存错误放大成读接口错误。

---

## 5. 写后读一致性约定（现在就要写下来）

当前读写同库、同事务，**强一致**，写完立刻查一定能看到。

一旦将来给读侧接了**读副本或 ES 读模型**，必须遵守：

1. **写后 N 秒内**（建议 1s）的读请求走主库；或
2. 读接口带 `version` 参数时，按版本号判断是否已同步，未同步回退主库；
3. 不允许在"刚保存 → 立刻列表刷新"路径上直接读从库（这是最终一致最典型的坑）。

---

## 6. 迁移清单（按优先级）

| 顺序 | 模块 | 入口 | 理由 |
| :--- | :--- | :--- | :--- |
| 1 | trade | 订单分页 / 退款列表 | 查询最重、字段最多、最容易被写服务污染 |
| 2 | learning | 笔记 / 问答分页 | 多表 + 统计 |
| 3 | user | 用户管理分页 | 多条件筛选 |
| 4 | exam / message / promotion | 各自管理端分页 | 相对简单，可当练习 |

每迁移一个入口的步骤：

1. 定义 `XxxQueryMapper` + 查询行模型 + XML（不硬套 `BaseMapper`）；
2. 定义 `XxxQueryService` + 实现（`@Transactional(readOnly=true)`，只依赖 Mapper / 只读客户端）；
3. Controller 只调用新查询服务；
4. **删除写服务里的旧查询实现**，避免两套 SQL 长期并存、结果悄悄不一致；
5. 补一条 `CourseQueryMapperXmlTest` 式契约测试 + 接口回归。

---

## 7. 本次清理记录

- 删除未使用的 `Model/Query/CoursePageQuery`（与 `Model/Dto/CoursePageQuery` 同名，容易误用；唯一在用的在 Dto 包）。
- 新增 `CourseCacheInvalidator`：写侧与兼容入口共用同一套缓存失效逻辑，避免键变更时漏改。
- 新增 `CqrsConventionTest` / `CourseQueryMapperXmlTest`。

---

## 8. Mapper 接口如何使用 XML

课程服务启动时，`@MapperScan("com.tjxt.tjcourse.Mapper")` 找到 Java 接口并注册 Mapper 代理，供 Service 注入。`mybatis-plus.mapper-locations: classpath*:/mapper/**/*.xml` 找到 `resources/mapper` 下的 XML 并解析其中的 SQL。写侧 MyBatis-Plus Mapper 与读侧 XML Mapper 共享数据源和事务。 [接口扫描](../../tj-course/src/main/java/com/tjxt/tjcourse/CourseApplication.java#L35) · [XML 加载配置](../../docker/nacos/course-service.yaml#L38)

调用 `queryMapper.selectPublishedPage(page, query)` 时，代理用 **接口全名 + 方法名** 查找已登记的 SQL。XML 中 `<mapper namespace="com.tjxt.tjcourse.Mapper.CourseQueryMapper">` 对应接口全名，`<select id="selectPublishedPage">` 对应方法名，因此登记键是 `com.tjxt.tjcourse.Mapper.CourseQueryMapper.selectPublishedPage`。 [Java Mapper](../../tj-course/src/main/java/com/tjxt/tjcourse/Mapper/CourseQueryMapper.java#L31) · [SQL 定义](../../tj-course/src/main/resources/mapper/CourseQueryMapper.xml#L65) · [MyBatis-Spring Mapper](https://mybatis.org/spring/mappers.html)

### 查询条件怎么加进 SQL

接口用 `@Param("query")` 将查询对象命名为 `query`，XML 就可以用 `query.keyword` 和 `query.firstCateId` 读取它的字段。下面是课程 Mapper 里的两个筛选条件。

```xml
<if test="query.keyword != null and query.keyword != ''">
    AND c.name LIKE CONCAT('%', #{query.keyword}, '%')
</if>
<if test="query.firstCateId != null">
    AND c.first_cate_id = #{query.firstCateId}
</if>
```

`<if>` 相当于 MyBatis-Plus Wrapper 里「满足条件才添加筛选」的写法。传了关键词就加名称匹配，只传一级分类就只加分类筛选。`#{query.keyword}` 负责把值绑定到 SQL 的 `?` 占位符。课程查询通过 `<include refid="pageConditions"/>` 引用这组条件，同时在 `<where>` 中始终保留 `c.deleted = 0`。`<where>` 有条件时会补上 `WHERE`，也会去掉开头多余的 `AND` 或 `OR`。 [课程动态条件](../../tj-course/src/main/resources/mapper/CourseQueryMapper.xml#L17) · [MyBatis 动态 SQL](https://mybatis.org/mybatis-3/dynamic-sql.html) · [参数绑定](https://mybatis.org/mybatis-3/sqlmap-xml.html#parameters)

查询结果按 `resultType` 映射成 `CoursePageRow`。项目的 `CourseQueryMapperXmlTest` 会直接解析 XML，并检查登记键是否与 Java 接口匹配。 [XML 加载测试](../../tj-course/src/test/java/com/tjxt/tjcourse/CourseQueryMapperXmlTest.java#L27)
