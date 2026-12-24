# 数据库

> **状态**：现行
> **最后核对**：2026-12-24
> **适用**：业务库划分、库表关系与迁移纪律；表数以 `db/schema.sql` 与 `scripts/check-docs-drift.mjs` 的输出为准。

> 14 个业务库维护 **79 张业务表（另有 12 张 LIKE 复制表）和 3 个报表视图**。Nacos 和 Seata 的 14 张基础设施表也收录在 ER 图中。
> 这份文档说明"每个库存什么、表结构从哪来、搜索索引怎么同步"。
>
> 本地启动与重置数据库见 [`local-development.md`](../deployment/local-development.md) §4。

---

## 1. 业务库总览

| 库 | 表数 | 服务的谁 | 表结构来源 |
| :--- | ---: | :--- | :--- |
| `tj_auth` | 7 | auth-service | 课程原始导出（含种子数据） |
| `tj_user` | 3 | user-service、mp-api | 基础表和小程序账号迁移 |
| `tj_course` | 18 | course-service | 基础表、`undo_log` 和评价回复迁移 |
| `tj_exam` | 6 | exam-service | 课程原始导出（含 `undo_log`） |
| `tj_media` | 2 | media-service | 课程原始导出 |
| `tj_message` | 7 | message-service | 课程原始导出 |
| `tj_pay` | 3 | pay-service | 课程原始导出 |
| `tj_search` | 1 | search-service | 课程原始导出 |
| `tj_trade` | 5 | trade-service | 课程原始导出（含 `undo_log`） |
| `tj_learning` | 10 | learning-service | **依据老项目实体重建**（含消息去重表，无种子数据） |
| `tj_promotion` | 5 | promotion-service | **依据老项目实体重建**（含 Seata `undo_log`，无种子数据） |
| `tj_remark` | 2 | remark-service | **依据老项目实体重建**（无种子数据） |
| `tj_data` | 0 | data-service | 迁移 003/004 创建 3 个报表视图 |
| `tj_aigc` | 3 | aigc-service | 学习助手会话、知识资料和调用统计 |

> `tj_learning`、`tj_promotion` 和 `tj_remark` 的表结构按老项目实体重建。
> 字段长度、索引和唯一约束可能与课程原始 DDL 有差异。这三个库的基础脚本无种子数据。
>
> 若你拿到官方 DDL，直接用官方版本替换 `db/schema.sql` 里对应段落即可
> （替换时保留 `CREATE DATABASE` / `USE` 语句）。重建的 DDL 在文件里带 `-- 说明：` 注释块标注。

---

## 2. 文件与初始化

| 文件 | 内容 |
| :--- | :--- |
| `db/schema.sql` | 14 个业务库的 79 张基础表、3 个报表视图与种子数据（含小程序 `mp_account`） |
| `db/migrations/` | 已删除：历史增量已并入 `db/schema.sql`；各服务的增量脚本在 `<service>/src/main/resources/db/migration/`（`V2__*` / `V3__*`），`V1__baseline.sql` 由 `scripts/generate-flyway-baselines.mjs` 从 schema.sql 生成 |
| `TJ_Project_Mp_Api/db/migrations/001_mp_tables.sql` | 小程序 BFF 仓库的建表脚本（历史参考；新库以 `db/schema.sql` 为准） |
| `db/nacos-seata.sql` | `nacos` 库（10 张表 + 默认管理员 `nacos/nacos`）与 `seata` 库（4 张事务表） |
| [`db/ER/tianji-xuetang.drawdb.json`](../../db/ER/tianji-xuetang.drawdb.json) | 带坐标、分区和主要关系线的 DrawDB 图 |
| [`db/ER/tianji-xuetang-api-er.dbml`](../../db/ER/tianji-xuetang-api-er.dbml) | 带库名、字段索引及业务关系的 DBML 模型 |

基础 SQL 由 Kubernetes ConfigMap 挂载到 MySQL 的 `docker-entrypoint-initdb.d`。
`01-schema-*.sql` 和 `99-nacos-seata.sql` 在空数据卷首次启动时执行。
`tj-db-service-users-init` 创建业务库账号并授权，`tj-mp-db-init` 执行小程序 BFF 的建表 SQL。
Java 业务库的 Flyway 迁移由各服务启动时触发。[初始化 Job](../../k8s/init/jobs.yaml) · [Flyway 迁移](#6-迁移纪律)

> 更新基础 SQL 后，已有 Java 业务库通过对应服务的版本化迁移补齐结构。
> Flyway 的 `V1__baseline.sql` 由脚本生成，CI 用 `--check` 校验它与 `schema.sql` 的一致性。
> 使用独立测试集群或全新 PVC 验证初始化，保留已有数据卷。

课程浏览量使用 `course_view_flush_log` 记录 Redis 已处理批次。它和 `course.view_count` 的累加在同一个 MySQL 事务中完成，定时任务重复执行同一批次时不会重复增加。每轮默认最多处理 200 个批次（`tj.course.views.flush-max-batches`），积压时先处理已生成的批次，新浏览继续按课程累计。已有数据库需要先执行 `db/schema.sql` 中该表的建表段，再发布课程服务。

上表中的 14 个 Java 业务服务分别从 Nacos 的 `<服务名>.yaml` 加载 `spring.datasource`。例如课程服务从 [course-service.yaml](../../docker/nacos/course-service.yaml) 读取 `tj_course` 的连接参数，学习助手从 [aigc-service.yaml](../../docker/nacos/aigc-service.yaml) 读取 `tj_aigc` 的连接参数。网关无需业务数据库。

各模块的 `application.yaml` 指定服务名、导入清单和 Flyway 迁移脚本路径。服务启动时先加载参数，Spring Boot 创建数据源后，Flyway 才能在对应的库里执行迁移。详见[配置选择与导入流程](../deployment/configuration.md)。

---

### 课程编辑版本

`course` 和 `course_draft` 使用 `version` 记录课程编辑和状态变更。管理端读取列表或编辑内容时取得版本，保存时带回。版本匹配才会写入并递增，冲突返回 HTTP 409，管理员刷新后可以基于最新内容重新编辑。草稿和子表在同一个事务内保存。

基本信息、教师、上下架在请求体传 `version`。目录、视频、题目和删除在查询参数传 `version`。编辑子表前可通过 `GET /v2/courses/draftVersion/{id}` 读取草稿版本。

上架、下架时延续版本，避免旧页面在草稿重建后仍能提交。浏览量和评分继续独立汇总。初始化 SQL 已包含两个版本字段，旧的本地测试库可以从新脚本重新初始化。

## 3. 查看 ER 图

在 DrawDB 中选择 **MySQL → 文件 → 导入 → JSON**，打开 [DrawDB 图](../../db/ER/tianji-xuetang.drawdb.json)。图中预排了 16 个业务和基础设施区域，表间留有走线通道。保持编辑器默认的注释显示设置，可按图中排版查看字段和连线。 [DrawDB](https://www.drawdb.app/)

需要查看全部业务关系或编辑模型时，在 dbdiagram 打开 [DBML 文件](../../db/ER/tianji-xuetang-api-er.dbml)，可按账号鉴权、课程学习、交易支付、消息与助手、基础设施切换视图。实线对应数据库外键，虚线对应业务关联。 [dbdiagram](https://dbdiagram.io/)

两份图都覆盖基础结构和迁移定义的 **91 张物理表**（79 张定义表 + 12 张 LIKE 复制表）。课程、考试、交易和优惠库的四张 `undo_log` 各自保留。`tj_data.today_metrics`、`tj_data.dashboard_daily`、`tj_data.dashboard_course_totals` 是报表视图。赛季积分榜 `points_board_<season>` 按部署数据生成，图中保留其模板 `points_board`。

DrawDB 会提示六张表没有主键。四张 Seata `undo_log` 使用 `(xid, branch_id)` 复合唯一索引，`nacos.roles` 使用 `(username, role)`，`nacos.permissions` 使用 `(role, resource, action)`。图中按建表 SQL 保留这些索引。

---

## 4. MySQL → Elasticsearch：Canal 与 MQ 的分工

搜索索引有**两条**同步通道，它们是**分工**而不是二选一：

### 4.1 Canal（行字段）

`k8s/infra/middleware.yaml` 中的 Canal 只监听 `tj_course\..*`，
Canal Adapter 按 `docker/canal-adapter/es7/course.yml` 把 `course` 表的**行字段**写入 ES 的 `course` 索引，
用课程 `id` 作为文档 `_id`。软删除也会同步 `deleted = 1`，供搜索服务过滤。

在 Kubernetes 中，Adapter 通过 `tj-es-auth-proxy:9201` 访问 ES。启动时先等 Canal 可连接，
再通过代理请求 `HEAD /course`。只有返回 HTTP 200 才会开始同步。若一直等待，先查代理日志，
401 通常表示认证失败，404 通常表示索引尚未建好。

**写入失败怎么处理？** `docker/canal-adapter/application.yaml` 配置了 `retries: -1`。
Adapter 1.1.7 写入抛出异常时，会回滚本批次的消费进度并重试，成功后才确认。
回滚不会撤销已经写入 ES 的文档。若同一条数据持续报错，后续批次会等待，需要排查 Adapter 日志并修复原因。
即使重试次数耗尽，`terminateOnException: true` 也会让同步暂停，保留未确认的批次。
ES 批量响应中单条记录的 404 只记日志，不会触发这套重试。

它的 SQL **故意不含** `sold` / `teacher`：

- `sold`（销量）由订单事件自增；
- `teacher` 在 `course_teacher` 子表里。

两者都由**应用侧**维护 —— 否则 Canal 用单表行数据会把它们覆盖掉。

### 4.2 MQ（动作语义）

`course.topic` 上的三个事件负责"上架 / 下架 / 完结"：

- **上架**要把 `teacher` 等 Canal 拿不到的字段一起写进索引（经 gRPC 取 `CourseSearchDTO`）；
- **下架 / 完结**要把文档从索引里删掉。

> **课程上下架同步 ES 的设计取舍**
> 为便于学习，`course.up` 和 `course.down` 保留 MQ 直发，不改用 Outbox。这个决定仅适用于这两个事件。
> `CourseDraftServiceImpl` 先执行 SQL，再调用 `mqHelper.send`，此时 MySQL 事务尚未提交。
> 例如，搜索服务可能已经删除了 ES 文档，随后下架事务却回滚了。此时课程仍在售，搜索结果里却可能找不到它。
> 反过来，如果 `send` 返回 `false`，当前代码只记录错误，MySQL 事务仍可能提交。

### 4.3 结论

| 变化类型 | 走哪条 |
| :--- | :--- |
| 改名、改价、换分类（非上下架的行字段） | **Canal** |
| 上架 / 下架 / 完结 | **MQ** |

**学员权益不受课程事件影响**：学习有效期由 `learning_lesson.expire_time` 决定
（下单支付时按课程的 `validDuration` 写入），与"课程完结/下架"无关。
所以 `course.expire` / `course.down` 的消费者只动 ES 索引、**不动学员课表**，这是设计如此。

细节与绑定矩阵见 [`mq.md`](mq.md) §4.4。

### 4.4 `course` 索引的 mapping 是手工建的

`docker/elasticsearch/init-course-index.ps1` 建/校验 `course` 索引，**必须用它建**，
不能靠 ES 动态映射。原因：

- **Canal 发过来的 MySQL datetime 不是 ISO 文本**。动态映射会把它判成 `text`，
  之后按 `publishTime` 排序就会报 `Fielddata is disabled on text fields`；
- `name` 需要 IK 分词（`ik_max_word` 建索引 / `ik_smart` 查询）；
- `sold` 必须存在（要按它排序）；
- `teacher` 必须是数值（teacher id）。

脚本建完后会**读回 `_mapping` 逐项校验**，任何一项类型不符就 `exit 1`，所以它是幂等且可自证的。

---

## 5. 排查手册

| 现象 | 排查方向 |
| :--- | :--- |
| 启动时报 `Failed to determine a suitable driver class` | 检查服务名对应的 Nacos 配置是否已发布并导入，再检查 `spring.datasource.url` 和运行时 JDBC 驱动 |
| `tj-auth` 执行 Flyway V2 时提示 `Unknown column 'code' in 'privilege'` | 旧库缺少 V2 依赖的 `privilege.code`。备份后检查 V2 已执行到哪一步，补齐前置列和种子数据，再按[迁移失败与校验和不一致](#迁移失败与校验和不一致)处理后重试。 |
| 改了 `db/schema.sql` 但库里没变化 | 初始化脚本只在空数据卷首次启动时执行。已有业务库需要新增对应版本的 Flyway 迁移。 |
| ES 里按 `publishTime` 排序报 `Fielddata is disabled on text fields` | `course` 索引不是用 `init-course-index.ps1` 建的（被动态映射成了 `text`），删掉索引重跑该脚本 |
| 课程改名了但 ES 没更新 | 检查 MySQL 的 ROW 格式 binlog、Canal 订阅、Adapter 的 `Error sync and rollback` 日志和代理返回的状态码 |
| 课程销量不对 | `sold` **不归 Canal 管**，由订单事件（`order.pay` / `order.refund`）自增自减，检查 `order.topic` 的消费端 |
| 下架了但还能搜到 | `course.down` 的消费端（`listenCourseDown-in-0`）是否正常，见 `mq.md` |

## 6. 迁移纪律

### Flyway 如何运行

Flyway 按版本执行数据库迁移 SQL，并在目标库的 `flyway_schema_history` 表里记录结果。
本项目的 Java 服务引入 `spring-boot-starter-flyway` 和 `flyway-mysql`。Spring Boot 在服务启动时调用 Flyway，
从该服务的 `src/main/resources/db/migration/` 读取脚本，升级本服务对应的数据库。
[交易服务 Flyway 配置](../../tj-trade/src/main/resources/application.yaml) · [Spring Boot 数据库迁移](https://docs.spring.io/spring-boot/how-to/data-initialization.html)

#### 文件名怎么指定版本

项目的版本化 SQL 使用 `V<版本号>__<变更说明>.sql`。以 `V4__order_request_id.sql` 为例，
`V` 表示版本化迁移，`4` 是版本号，两个下划线用于分隔版本和说明。版本号在同一个迁移目录里必须唯一，
Flyway 按数值排序，所以 `V10` 排在 `V9` 后面。不同服务可以各自有一个 V4。

Flyway 也支持 `R__<变更说明>.sql`。这类脚本按内容校验和决定是否再次执行，适合用 `CREATE OR REPLACE VIEW`
维护视图定义。项目当前使用 V 系列迁移，报表视图随 `tj-data` 的版本化脚本更新。
[版本化迁移](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/versioned-migrations) · [可重复迁移](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/repeatable-migrations)

#### 数据库怎么记录已执行的版本

交易库执行 V4 成功后，Flyway 会在 `tj_trade.flyway_schema_history` 记录版本 `4`、脚本名、校验和、
执行时间和成功状态。下次启动时，它用这张表区分已执行和待执行的脚本，也会检查已执行脚本的校验和是否匹配。
SQL 正文仍在仓库的迁移文件里。[Flyway 迁移历史表](https://documentation.red-gate.com/flyway/flyway-concepts/migrations/flyway-schema-history-table)

```sql
SELECT installed_rank, version, type, script, checksum, installed_on, success
FROM tj_trade.flyway_schema_history
ORDER BY installed_rank;
```

`installed_rank` 是历史表里的登记顺序，`version` 是脚本的版本号。看到 `version=1, type=SQL` 代表 V1 脚本已执行，
`version=1, type=BASELINE` 代表 Flyway 将已有结构登记为版本 1。各业务库有独立的迁移历史。

#### 空库和已有库的启动流程

| 目标库的状态 | 启动服务时怎么处理 |
| :--- | :--- |
| 已创建空库 | 按顺序执行 `V1__baseline.sql` 和后续版本。 |
| 已通过 `schema.sql` 建表，尚无迁移历史 | `baseline-on-migrate: true` 会登记 `baseline-version: 1`，从高于 V1 的版本开始执行。 |
| 迁移历史已经存在 | 校验已执行版本，接着执行待迁移版本。 |

V1 含 `DROP TABLE`，从 V1 建表的流程用于空库。按 Flyway 初始化空库时，支付库先于交易、促销和用户库，
因为后三个库的 V1 用 `LIKE` 引用支付库的 Outbox 表。数据服务的报表视图依赖多个业务库，最后启动。
`baseline-version` 用于接管已有库时设定起点，日常升级通过新增版本文件推进。
[Flyway 自动基线](https://documentation.red-gate.com/flyway/reference/configuration/flyway-namespace/flyway-baseline-on-migrate-setting)

### 新增一次迁移

1. 把新环境需要的最终结构同步到 `db/schema.sql`，执行 `node scripts/generate-flyway-baselines.mjs` 重新生成 V1。CI 使用同一脚本的 `--check` 模式验证生成结果。
2. 在对应服务追加一个版本文件，写从旧结构升级的 SQL。比如交易库的 [V4 下单请求号迁移](../../tj-trade/src/main/resources/db/migration/V4__order_request_id.sql) 先查 `information_schema`，缺了 `order.request_id` 或 `(user_id, request_id)` 唯一索引才执行对应的 `ALTER TABLE`。如果 V1 或初始化 SQL 已经建好这两项，V4 会跳过修改。
3. 先在旧库副本验证，再部署包含新迁移的服务版本。启动后用历史表确认新版本的 `success=1`，并查字段、索引或种子数据是否达到预期。手工用 MySQL 客户端执行 SQL 时，Flyway 的历史表不会自动登记这个版本。

K8s 的账号初始化脚本给大多数业务账号授予本库的 `SELECT`、`INSERT`、`UPDATE`、`DELETE` 权限，
学习库有积分榜所需的额外 DDL 权限。首次创建迁移历史表、加列或加索引都需要对应的 DDL 权限。
按这套清单部署时，要先确认 Flyway 实际用的账号是否具备本次迁移所需权限。
Spring Boot 支持用 `spring.flyway.url`、`spring.flyway.user` 和 `spring.flyway.password` 为迁移单独配置连接。
[K8s 业务账号授权](../../k8s/infra/platform-config.yaml#L4561) · [Spring Boot Flyway 数据源](https://docs.spring.io/spring-boot/how-to/data-initialization.html)

#### 迁移失败与校验和不一致

已执行的版本化脚本以追加新版本的方式修正。本项目的 V1 从当前 `schema.sql` 生成，因此重新生成后，
曾经实际跑过旧 V1 的数据库可能报校验和不一致。以版本 1 建立 `BASELINE` 记录的库没有执行过 V1，
不涉及该文件的历史校验和。已执行过旧版 `tj-auth` V2 的开发库也可能遇到同类校验错误。

处理前先核对历史表、变更差异和数据库实际结构。遇到校验和不一致，先确认是预期的 V1 重新生成还是脚本被误改，
处理校验差异后再执行后续版本。失败的 MySQL 迁移可能已经执行了部分 DDL，重试前需要检查并处理这些改动。
确需执行 `flyway repair` 时，使用与 `migrate` 相同的迁移目录。它修复历史记录，实际表结构和数据由迁移 SQL 处理。
[Flyway repair](https://documentation.red-gate.com/flyway/reference/commands/repair)

### PostgreSQL 与 psql

Flyway 可以迁移 PostgreSQL，SQL 文件仍可以叫 `V1__baseline.sql`、`V2__add_column.sql`。
Java 项目接入时，使用 PostgreSQL JDBC 驱动、`flyway-database-postgresql` 模块和 PostgreSQL 连接地址。
当前项目使用 MySQL，现有脚本中的 `USE`、`ADD UNIQUE KEY` 等写法需要按 PostgreSQL 的语法改写。

`psql` 是 PostgreSQL 的命令行客户端，可以查 `flyway_schema_history`，也可以用 `psql -f` 手动执行兼容的 SQL。
要让 Flyway 执行并登记迁移，通过 Spring Boot 启动服务或运行 `flyway migrate`。迁移脚本若由 Flyway 执行，
应使用数据库支持的 SQL，`psql` 专用的 `\set` 由客户端自身解释。
[Flyway PostgreSQL 支持](https://documentation.red-gate.com/flyway/reference/database-driver-reference/postgresql-database)

### 6.1 增量脚本台账

| 库 | 脚本 | 内容 |
| :--- | :--- | :--- |
| `tj_promotion` | `V2__upgrade_existing_db.sql` | outbox 重试/死信、`processed_event` 消费幂等表等既有增量（幂等，先查 `information_schema` 再 `ALTER`） |
| `tj_promotion` | `V3__user_coupon_unique.sql` | 2026-12-13：`user_coupon` 增加唯一键 `uk_user_coupon_user_coupon (user_id, coupon_id)`，消费端重复投递的最终防线。先查 `information_schema.STATISTICS` 判断列集合恰好为 `(user_id, coupon_id)` 的唯一索引是否存在，再用 `PREPARE/EXECUTE` 条件执行 `ALTER`；新库（V1 已含该键）为 no-op，可重复执行。旧库若已有重复数据，`ADD UNIQUE KEY` 会失败（不隐式删券），需先按脚本头部 SQL 手工合并。 |
| `tj_pay` | `V3__outbox_deadletter_resolved.sql` | 2026-12-13：`outbox_dead_letter` 增加 `resolved_at` / `resolved_note` 与 `idx_dead_letter_resolved_at`，并建 `outbox_dead_letter_archive`。先查 `information_schema.COLUMNS/STATISTICS` 再 `PREPARE/EXECUTE`，新库（V1 已含）为 no-op。 |
| `tj_trade` | `V3__outbox_deadletter_resolved.sql` | 同上（`tj_trade` 库）。 |
| `tj_promotion` | `V4__outbox_deadletter_resolved.sql` | 同上（`tj_promotion` 库；该服务 V3 已被 `user_coupon` 占用）。 |
| `tj_user` | `V3__outbox_deadletter_resolved.sql` | 同上（`tj_user` 库）。 |
| `tj_trade` | `V4__order_request_id.sql` | 2026-12-18：`order` 增加 `request_id`（客户端下单幂等键）与唯一索引 `uk_order_user_request (user_id, request_id)`；先查 `information_schema.COLUMNS/STATISTICS` 再 `PREPARE/EXECUTE`，可重跑。新库（V1 已含）为 no-op；逻辑删除的订单仍占用该键（同请求号回放返回原单）。 |

死信迁移的发布顺序：四个服务先执行 V3/V4（启动时 Flyway 自动执行，或手工跑脚本，均先备份），
确认死信表已有 `resolved_at`/`resolved_note`、归档表已建好，再启用归档 CronJob
（`k8s/infra/outbox/archive-cronjob.yaml`）。死信保留与人工处理流程见该目录 README。

发布顺序：先让目标库执行/应用 V3（启动服务时 Flyway 会自动执行），确认唯一键存在后再发布消费端代码。
旧库存在重复记录时，V3 执行失败前不会加键，`saveUserCoupon` 依赖的唯一键冲突也不会发生。
必须先把重复券合并（优先保留已使用/最早的一张），再重跑 V3。

### 6.2 表结构与 ER 图的 CI 检查

`db/schema.sql` 和 `db/ER/*.dbml` 是同一套模型的两份载体：前者建库，后者画 ER 图。
`scripts/check-docs-drift.mjs` 按「库.表」对账两份文件的表名、列名和列数，只读文本，
不改任何文件。

- `node scripts/check-docs-drift.mjs --model-only` 对比 `db/schema.sql` 和 `db/ER/*.dbml`。
  CI 的 `build` job 在 Flyway V1 校验之后执行这一步。两份文件有差异时命令以状态码 1 退出，构建检查失败。
- 本地复现和修复：先跑同一条命令看差异，再手工补 `db/schema.sql` 或 DBML；脚本不会
  自动修复。`--json` 输出机器可读结果。
- OpenAPI 快照与接口实现的检查以 `--report-only` 运行，差异会出现在 CI 报告中。
  [OpenAPI 对账说明](../operations/openapi.md)
