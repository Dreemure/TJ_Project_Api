# 数据库

> **状态**：现行
> **最后核对**：2026-12-13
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
`01-schema-*.sql` 和 `99-nacos-seata.sql` 在空数据卷首次启动时执行。`tj-db-service-users-init` 和 `tj-mp-db-init` Job 分别运行后端与小程序迁移。

> 更新基础 SQL 后，已有 MySQL 数据卷需要手工执行对应的增量 DDL（仓库不再维护 `db/migrations` 目录）。
> Flyway 的 `V1__baseline.sql` 是生成物，不要手改；CI 会跑 `--check` 校验它与 schema.sql 一致。
> 使用独立测试集群或全新 PVC 验证初始化，保留已有数据卷。

课程浏览量使用 `course_view_flush_log` 记录 Redis 已处理批次。它和 `course.view_count` 的累加在同一个 MySQL 事务中完成，定时任务重复执行同一批次时不会重复增加。每轮默认最多处理 200 个批次（`tj.course.views.flush-max-batches`），积压时先处理已生成的批次，新浏览继续按课程累计。已有数据库需要先执行 `db/schema.sql` 中该表的建表段，再发布课程服务。

各业务服务使用上表对应的数据源。学习助手的数据源在 `tj-aigc` 的 `application.yaml`，其他业务服务主要由 Nacos 下发。网关无需数据库。

所以"某个服务起不来、报 `Failed to determine a suitable driver class`"时，
先检查这个服务的 Nacos 配置里有没有 `spring.datasource.url`。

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
由 `docker/canal-adapter/es7/course.yml` 把 `course` 表的**行字段** upsert 进 ES
（`_index: course`、`_id: id`、`WHERE deleted = 0`）。

它的 SQL **故意不含** `sold` / `teacher`：

- `sold`（销量）由订单事件自增；
- `teacher` 在 `course_teacher` 子表里。

两者都由**应用侧**维护 —— 否则 Canal 用单表行数据会把它们覆盖掉。

### 4.2 MQ（动作语义）

`course.topic` 上的三个事件负责"上架 / 下架 / 完结"：

- **上架**要把 `teacher` 等 Canal 拿不到的字段一起写进索引（经 gRPC 取 `CourseSearchDTO`）；
- **下架 / 完结**要把文档从索引里删掉。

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
| 服务起不来：`Failed to determine a suitable driver class` | 该服务的 Nacos 配置缺 `spring.datasource.url` |
| `tj-auth` 启动报 Flyway `V2` 失败：`Unknown column 'code' in 'privilege'` | 旧数据卷是用旧版 `schema.sql` 初始化的（没有 `privilege.code` 列），V2 又假设 V1 已跑过。先备份，再补 `code` 列与种子、删除 `flyway_schema_history` 里 `version=2 AND success=0` 的行，重试启动；新环境直接用当前 `schema.sql` 初始化即可 |
| 改了 `db/schema.sql` 但库里没变化 | 初始化脚本只在**空数据卷**时执行；要么手动补 DDL，要么 `down -v` 重来 |
| ES 里按 `publishTime` 排序报 `Fielddata is disabled on text fields` | `course` 索引不是用 `init-course-index.ps1` 建的（被动态映射成了 `text`），删掉索引重跑该脚本 |
| 课程改名了但 ES 没更新 | Canal / canal-adapter 是否在跑、binlog 是否开启（compose 里 MySQL 已配 `binlog ROW`） |
| 课程销量不对 | `sold` **不归 Canal 管**，由订单事件（`order.pay` / `order.refund`）自增自减，检查 `order.topic` 的消费端 |
| 下架了但还能搜到 | `course.down` 的消费端（`listenCourseDown-in-0`）是否正常，见 `mq.md` |

## 6. 迁移纪律

各服务的迁移脚本在 `src/main/resources/db/migration/`，`V1__baseline.sql` 是
`scripts/generate-flyway-baselines.mjs` 从 `db/schema.sql` 生成的基线。

- **V1 是生成物，不要手改**：表结构以 `db/schema.sql` 为准；改完后重新运行
  `node scripts/generate-flyway-baselines.mjs`，CI 用 `--check` 校验 V1 与 schema.sql 一致。
  重新生成会改变 V1 的 checksum：`flyway_schema_history` 里已经执行过旧 V1 的库（用 Flyway
  从空库跑起来的）在升级前要先 `flyway repair`，否则启动时会报 `Validate failed`；
  以 baseline 记录建立的旧库没有 V1 checksum，不受影响。不要手工编辑 V1。
- **已执行过旧 V2 的库要 `flyway repair`**：2026-12-13 修正了 `tj-auth` 的
  `V2__upgrade_existing_db.sql`——`role_privilege` 不再写死 id=79，改为按权限码
  `system:error:view` 幂等插入（V1 已含该关联的库重复执行为 no-op）。文件内容变了，
  checksum 也随之改变：已经跑过旧版 V2 的本地开发库，升级前要执行 `flyway repair`
  （只改 `flyway_schema_history` 的校验和），或者删库重新初始化；否则 Flyway 启动校验
  会报 `Validate failed: Migration checksum mismatch for version 2`。只跑过 V1 的旧库
  和尚未执行 V2 的新库不受影响。
- **变更只加 V2+**：任何表结构或种子数据的变更（新增列、新表、权限码等）都先写进
  `db/schema.sql`，再新增一个 `V2__*.sql`（后续 `V3__*.sql`）。新脚本必须幂等：
  `CREATE TABLE IF NOT EXISTS`、先查 `information_schema` 再 `ALTER`、`INSERT ... ON DUPLICATE KEY UPDATE`
  或 `INSERT IGNORE`；重复执行不报错，也不重复插种子。
- **新环境二选一**：要么导入 `db/schema.sql`（或由 `docker-entrypoint-initdb.d` 执行），要么建空库
  让服务启动时 Flyway 依次执行 `V1`、`V2`、`V3`……两者**不能混用**：schema.sql 已建表后不要再让
  Flyway 从 V1 跑一遍（V1 含 `DROP TABLE`），反之亦然。走 Flyway 时空库要按依赖顺序启动服务：
  `pay` 先于 `trade`/`promotion`/`user`（V1 的 outbox 表用 `LIKE tj_pay.outbox_event`），
  `data` 最后（视图依赖其它库）；否则 V1 会因跨库对象不存在而失败。
- **旧库升级**：已有库在 `flyway_schema_history` 里只有 baseline 记录，V1 不会重跑，需要 V2+ 补齐。
  步骤：1）**先备份该库**；2）启动对应服务，Flyway 自动执行尚未应用的 V2/V3；或 3）用 mysql 客户端
  手工执行该服务的 `V2__*.sql` / `V3__*.sql`（同样先备份）。完成后确认 `flyway_schema_history` 中
  对应版本的 `success = 1`。
- **验证**：MySQL 8.4 空库按依赖顺序执行 14 个 V1，再执行各 V2/V3，对象数应与 `db/schema.sql` 一致
  （2026-12-13 为 91 个 CREATE TABLE + 3 个视图）；旧库副本执行 V2/V3/V4 后抽查 `system:error:view`、
  outbox 列/死信表/死信归档表、`mp_account`、`client_error_log`、`course_evaluation_reply`，以及
  `user_coupon` 的唯一键 `uk_user_coupon_user_coupon (user_id, coupon_id)` 是否补齐。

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
旧库存在重复记录时，V3 执行失败前不会加键，`saveUserCoupon` 的 `DuplicateKeyException` 兜底也不会触发；
必须先把重复券合并（优先保留已使用/最早的一张），再重跑 V3。

### 6.2 模型对账（CI 门禁）

`db/schema.sql` 和 `db/ER/*.dbml` 是同一套模型的两份载体：前者建库，后者画 ER 图。
`scripts/check-docs-drift.mjs` 按「库.表」对账两份文件的表名、列名和列数，只读文本，
不改任何文件。

- **数据模型是硬门禁**：`node scripts/check-docs-drift.mjs --model-only` 只读
  `db/schema.sql` 与 `db/ER/*.dbml`，不扫 Controller、不读 openapi；有差异时退出码 1。
  CI 的 `build` job 在 Flyway V1 校验之后跑这一步，所以「改了 schema.sql 忘了同步
  DBML」会在合并前失败。
- 本地复现和修复：先跑同一条命令看差异，再手工补 `db/schema.sql` 或 DBML；脚本不会
  自动修复。`--json` 输出机器可读结果。
- 接口侧的对账还没进门禁（openapi 是导出快照，尚未重新导出），CI 里以
  `--report-only` 运行、只报告不阻断，见 [`openapi.md`](../operations/openapi.md) §对账。
