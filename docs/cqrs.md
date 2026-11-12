# 轻量级 CQRS 约定

本项目采用按职责拆分的轻量级 CQRS。写入和查询共享领域模型、仓储接口和基础设施，不额外引入事件溯源或两套数据库。

## 两个服务职责

- `CommandService` 负责事务、业务规则和聚合一致性。写服务可以使用 MyBatis-Plus 的通用 Mapper 完成简单持久化，但不负责复杂分页结果的组装。
- `QueryService` 只读数据。它使用专用 `QueryMapper` 和 XML，直接将查询行映射为 DTO，不调用写服务，也不通过查询接口修改数据。

## 当前落地

课程管理分页已经完成第一批拆分：

- `CourseController` 的 `/page` 只调用 `CourseQueryService`。
- 课程名称校验也由 `CourseQueryService` 统一读取正式课程和草稿课程。
- `CourseQueryMapper` 直接查询正式课程或草稿课程，并在 SQL 中完成分类名称和课程字段的组合。
- `CourseDraftQueryMapper` 负责草稿名称校验和分类统计，聚合查询放在 XML 中执行。
- `CourseQueryServiceImpl` 是独立的只读实现，只补充用户名称、报名人数等只读数据，然后返回 `CoursePageVO`。
- `CourseCommandService` 承接正式课程删除，事务和版本校验仍由 `CourseServiceImpl` 负责。
- `CourseDraftCommandService` 承接草稿保存、版本递增、上架和下架，`CourseDraftQueryServiceImpl` 承接草稿基础信息、版本读取和上架前校验。
- 原来位于写服务中的两段分页查询已经移除，避免写服务继续承担复杂查询组装。

## 新增模块的实现方式

1. 需要写入时，在对应模块定义 `XxxCommandService`，把事务边界、状态变化、版本校验和领域规则放在实现类中。
2. 需要复杂查询时，定义 `XxxQueryMapper`、查询行模型和 `XxxQueryService`。SQL 放到 `resources/mapper` 下的 XML，不硬套通用 `BaseMapper`。
3. 查询服务只依赖 QueryMapper、只读客户端和 DTO 映射逻辑。它不能依赖 CommandService，也不能在查询过程中写库、发起写操作或修改聚合。
4. 简单的单实体查询可以保留在领域服务中。只要查询需要多表连接、统计、分页或跨服务补充，就迁移到专用 QueryMapper。

## 配置要求

课程服务通过 `mybatis-plus.mapper-locations` 加载 `classpath*:/mapper/**/*.xml`。写侧的 MyBatis-Plus Mapper 与读侧的 XML Mapper 可以共存，使用同一数据源和同一事务基础设施。

后续迁移按接口入口逐步进行。每迁移一个查询入口，都应删除写服务中的旧查询实现，并补充编译检查和接口回归验证，避免两套查询逻辑继续产生差异。

`ICourseService` 和 `ICourseDraftService` 仍保留给课程内部 gRPC、目录保存和定时任务使用，它们是现有调用方的兼容入口。管理端课程分页、草稿基础信息、草稿版本读取、上架前校验以及课程写操作已经通过新的读写接口进入。课程草稿查询请求已经由独立的 `CourseDraftQueryServiceImpl` 提供，兼容入口只供尚未迁移的内部调用使用。
