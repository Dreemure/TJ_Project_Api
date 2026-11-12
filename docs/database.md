# 数据库

> 14 个业务库 / **71 张表**，加上 Nacos 与 Seata 两个基础设施库。
> 这份文档说明"每个库存什么、表结构从哪来、搜索索引怎么同步"。
>
> 本地启动与重置数据库见 [`local-development.md`](local-development.md) §4。

---

## 1. 业务库总览

| 库 | 表数 | 服务的谁 | 表结构来源 |
| :--- | ---: | :--- | :--- |
| `tj_auth` | 8 | auth-service | 课程原始导出（含种子数据） |
| `tj_user` | 2 | user-service | 课程原始导出（含种子数据） |
| `tj_course` | 17 | course-service | 课程原始导出（含 `undo_log`） |
| `tj_exam` | 6 | exam-service | 课程原始导出（含 `undo_log`） |
| `tj_media` | 2 | media-service | 课程原始导出 |
| `tj_message` | 7 | message-service | 课程原始导出 |
| `tj_pay` | 3 | pay-service | 课程原始导出 |
| `tj_search` | 1 | search-service | 课程原始导出 |
| `tj_trade` | 5 | trade-service | 课程原始导出（含 `undo_log`） |
| `tj_learning` | 10 | learning-service | **依据老项目实体重建**（含消息去重表，无种子数据） |
| `tj_promotion` | 5 | promotion-service | **依据老项目实体重建**（含 Seata `undo_log`，无种子数据） |
| `tj_remark` | 2 | remark-service | **依据老项目实体重建**（无种子数据） |
| `tj_data` | 0 | data-service | 空库（只为让服务能启动） |
| `tj_aigc` | 3 | aigc-service | 学习助手会话、知识资料和调用统计 |

> ⚠️ **注意 `tj_learning` / `tj_promotion` / `tj_remark` / `tj_data` 这四个库**：
> 前三个的表结构是按老项目实体（字段名/类型/注释）**反推**的，
> 字段长度、索引、唯一约束可能与课程官方 DDL 有差异，而且**没有种子数据**。
> `tj_data` 是因为老数据服务用 Redis 实现（没有 `@TableName` 实体），所以只建空库。
>
> 若你拿到官方 DDL，直接用官方版本替换 `db/schema.sql` 里对应段落即可
> （替换时保留 `CREATE DATABASE` / `USE` 语句）。重建的 DDL 在文件里带 `-- 说明：` 注释块标注。

---

## 2. 文件与初始化

| 文件 | 内容 |
| :--- | :--- |
| `db/schema.sql` | 14 个业务库 / 71 张表（含种子数据）。**结构的唯一事实来源** —— 新表直接加在这里，本项目不维护增量迁移脚本 |
| `db/nacos-seata.sql` | `nacos` 库（10 张表 + 默认管理员 `nacos/nacos`）与 `seata` 库（4 张事务表） |
| `db/ER/tianji-xuetang-api-er.dbml` | 天机学堂 API 的 DBML 模型，用于查看 ER 图 |

两个 SQL 通过 compose 的 `docker-entrypoint-initdb.d` 挂载为
`01-schema.sql` / `02-nacos-seata.sql`，
**只在数据卷为空（首次启动）时执行一次**。

> ⚠️ **改 SQL 文件不会自动生效**。表结构变更要在运行中的 MySQL 里手动补 DDL。
> 要重来一遍：`docker compose down -v` 再 `up -d`（`-v` 会删数据卷，数据全丢）。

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

`db/ER/tianji-xuetang-api-er.dbml` 是本项目的 **DBML** 模型文件。打开 <https://www.drawdb.app/> 或
<https://dbdiagram.io/>，导入 DBML 即可查看/编辑 ER 图。

两点说明：

1. **DBML 没有"库"的概念**，所以多个库里的同名表（如 `tj_course` / `tj_exam` / `tj_trade`
   都有的 `undo_log`）只画一次，文件里用 `TableGroup` 和注释标出归属。
2. 仓库里**没有** `ER.json`（历史 README 写错了），请使用上面的 `.dbml` 文件。

---

## 4. MySQL → Elasticsearch：Canal 与 MQ 的分工

搜索索引有**两条**同步通道，它们是**分工**而不是二选一：

### 4.1 Canal（行字段）

`docker/docker-compose.yaml` 里 canal 只监听 `tj_course\..*`，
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
| 改了 `db/schema.sql` 但库里没变化 | 初始化脚本只在**空数据卷**时执行；要么手动补 DDL，要么 `down -v` 重来 |
| ES 里按 `publishTime` 排序报 `Fielddata is disabled on text fields` | `course` 索引不是用 `init-course-index.ps1` 建的（被动态映射成了 `text`），删掉索引重跑该脚本 |
| 课程改名了但 ES 没更新 | Canal / canal-adapter 是否在跑、binlog 是否开启（compose 里 MySQL 已配 `binlog ROW`） |
| 课程销量不对 | `sold` **不归 Canal 管**，由订单事件（`order.pay` / `order.refund`）自增自减，检查 `order.topic` 的消费端 |
| 下架了但还能搜到 | `course.down` 的消费端（`listenCourseDown-in-0`）是否正常，见 `mq.md` |
