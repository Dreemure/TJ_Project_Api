# 搜索服务（tj-search）

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：`tj-search` 的 ES 索引、推荐位、首页热门搜索与排查手册。

> 服务端口 **10021**（gRPC 11021），数据库 `tj_search`，搜索数据在 **Elasticsearch** 的 `course` 索引。
> 本服务**只消费 MQ、不生产**（见 [`mq.md`](../data/mq.md) §4）。
>
> 索引的建表口径与同步通道见 [`database.md`](../data/database.md) §4。

---

## 1. 它负责什么

| 能力 | 入口 |
| :--- | :--- |
| 用户端课程搜索（分页 + 高亮） | `CourseController` → `ISearchService#queryCoursesForPortal` |
| 推荐位（精品好课 / 新课 / 公开课） | `RecommendController` → `queryBestTopN` / `queryNewTopN` / `queryFreeTopN` |
| **首页热门搜索词** | `SearchController` → `queryTrendingItems`（见 §4） |
| 我的兴趣（二级分类） | `InterestsController` → `IInterestsService` |
| 按课程名查 id（gRPC） | `SearchGrpcService` → `queryCoursesIdByName` |
| 索引同步（消费 MQ） | `CourseEventListener`（3 个）+ `OrderEventListener`（2 个） |

---

## 2. ES 客户端与索引

- 客户端是 **ES 8 官方 Java API**（`co.elastic.clients:elasticsearch-java`），
  不是老项目的 `RestHighLevelClient`。所有查询都改写成强类型 DSL，
  **索引名、文档 id、脚本语义、高亮行为保持不变**。
- 索引名 `course`，常量在 `CourseRepository.INDEX_NAME`；
  **属性名就是 ES 字段名**（`categoryIdLv1` / `publishTime` / `sold` …），一律不能改 ——
  改一个就会同时打断"写入索引"与"按字段查询/排序"。
- **本服务不建索引**：mapping/settings 由 `docker/elasticsearch/init-course-index.ps1` 建
  （幂等且会读回校验），行数据由 Canal 与 MQ 同步。

### 两处必须记住的过滤

1. **`deleted = 0` 必须始终带上**。软删除标记由 Canal 同步进 ES，
   不加这个过滤，已删除的课程会出现在搜索结果、推荐位和热搜里。
2. **`_source` 要收窄**。搜索接口用 `CourseVO.EXCLUDE_FIELDS` 排掉前端不需要的字段；
   热搜接口只取 4 个字段（见 §4）。

---

## 3. 推荐位与"我的兴趣"

`queryTopNCourseOnMarketByFree(isFree, sortBy)` 是三个推荐位的公共入口：

- **未登录**：按 `sortBy`（`sold` 销量 / `publishTime` 发布时间）倒序取全站 TopN；
- **已登录**：先查"我的兴趣"（二级分类 id 集合）——
  - 有 → 在这些分类里取 TopN；
  - 没有 → 回退到全站 TopN。

返回条数由 `tj.interests.top-number` 控制（见 `InterestsProperties`）。

> ⚠️ **这个配置在代码里必须给默认值**：老项目写的是 `private int topNumber;`（int 默认 0），
> 而仓库里**没有任何地方配它** —— `size(0)` 会让 ES 只回总数不回文档，
> 三个推荐接口全部返回空列表。这是"看起来服务是好的、就是没数据"的典型成因。

---

## 4. 首页热门搜索（`GET /v2/search/trending`）

前端首页搜索框的复合下拉用它。完整路径（走网关）是
`GET /search/v2/search/trending` —— 网关路由是 `Path=/search/** + StripPrefix=1`。

### 4.1 数据从哪来

**直接查 `course` 索引里销量最高的若干门课，把课程名当搜索词。**
不单独维护一张热搜词表。

为什么用课程名：

- **点了一定搜得到**。运营维护的词表最容易出的问题是"站内根本没有对应的课"，
  用户点了看到空结果，比没有热搜更伤；
- 排序理由对用户可见（**销量**），不需要靠灰度弱化之类的视觉掩饰。

### 4.2 返回结构（`TrendingItemVO`）

| 字段 | 说明 |
| :--- | :--- |
| `rank` | 排名，从 1 开始 |
| `id` | 课程 id（**字符串**，雪花号避免前端精度问题） |
| `name` | 搜索词 = 课程名，**纯文本** |
| `hot` | 是否热门：销量 ≥ `hot-threshold` |
| `fresh` | 是否新品：发布时间在 `new-within-days` 天内 |

### 4.3 三个打标/取数口径（都有理由）

1. **`name` 必须是纯文本**。搜索接口会把 ES 高亮标签（`<em>`）拼进课程名，
   而热搜词会被渲染进用户的搜索框、并作为参数发回后端 ——
   带标签会让搜索词本身失配（搜不到东西）。实现里显式做了标签剥离，
   **不依赖"恰好没开高亮"这一点**。
2. **「热」用绝对销量阈值，不用名次**。名次会随课程总数漂移：
   库里只有 5 门课时，前 3 名可能一门都没人买，那时打「热」标就是误导用户。
   绝对阈值表达的是"这门课确实有人在报名"。
3. **`new-within-days ≤ 0` 表示关闭「新」标**，前端会整块不渲染该徽标，
   而不是渲染一个假的。

### 4.4 配置（`docker/nacos/search-service.yaml`）

```yaml
tj:
  trending:
    top-number: 10       # 返回条数（前端两列布局，10 条 = 5 行）
    hot-threshold: 500   # 「热」标阈值：销量 >= 500
    new-within-days: 30  # 「新」标窗口：30 天内发布
```

代码里的默认值与上表一致（见 `TrendingProperties`），
所以**没配也不会退化成空列表** —— 这是吸取 §3 那个 `size(0)` 的教训。

### 4.5 前端对应的取舍

前端只负责渲染，**不自己判断"多少算热"**（否则会出现两份口径）。
交互上历史记录默认只占一行、可展开；热搜是两列 + 排名 + 徽标。
前端为什么不用套色徽章、不做灰度隐藏等，写在
`TJ_Project_Protal/src/components/HeaderSearch.vue` 的文件头注释里。

---

## 5. 排查手册

| 现象 | 排查方向 |
| :--- | :--- |
| 搜索/推荐全部返回空列表 | `tj.interests.top-number` 是不是 0（`size(0)` 只回总数不回文档） |
| 已删除的课程还能搜到 | 查询里漏了 `deleted = 0` 过滤（见 §2） |
| 按 `publishTime` 排序报 `Fielddata is disabled on text fields` | `course` 索引不是用 `init-course-index.ps1` 建的，被动态映射成了 `text`。删索引重跑该脚本 |
| 课程改名了但搜不到新名字 | Canal / canal-adapter 是否在跑（见 `database.md` §4） |
| 上架了但搜不到 | `course.up` 的消费端（`listenCourseUp-in-0`）是否正常；它会经 gRPC 取 `CourseSearchDTO`，**用户服务不可用不影响它，但 course 服务不可用会** |
| 销量不对 | `sold` 不归 Canal 管，由 `order.pay` / `order.refund` 消费端自增自减（见 `mq.md` §4.3） |
| 热搜为空 | ① `tj.trending.top-number` 是不是 ≤ 0；② ES 里有没有 `deleted = 0` 的课程；③ 前端请求的路径对不对（`/search/v2/search/trending`） |
| 热搜词点进去搜不到 | 检查是不是高亮标签没剥离（§4.3 第 1 条） |
| 老师姓名全显示"未知" | `userGrpcClient.queryUserByIds` 失败会降级返回空，日志里有 WARN；确认 user 服务与 gRPC 通道（见 `grpc.md`） |
