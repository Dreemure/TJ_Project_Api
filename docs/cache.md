# Redis 缓存策略

本文说明业务读缓存的统一约定。Redis 中还有令牌、权限快照、优惠券库存、点赞集合、
积分榜等业务状态，这些数据不是普通读缓存，不能套用本文的“删除后回源”模型。

## 1. 统一组件

读缓存统一使用 `tj-common` 的 `RedisCacheHelper`：

- key 自动增加 `tj:cache:v1:` 前缀；
- 值使用 Fastjson2 JSON 序列化，不依赖 Java 原生序列化；
- 安全环境会在 JSON 外再套一层 AES-256-GCM，Redis 中不保存业务明文；
- 正常缓存和空值墓碑使用不同 TTL；
- 所有正数 TTL 默认增加 `±20%` 抖动；
- 单 key 和批量缓存都只允许一个实例重建，其余请求短暂等待后重读；
- Redis 读写或重建锁异常时直接回源，业务查询异常不会被缓存；
- 写操作在事务提交后删除缓存，避免回滚误删，并缩小并发回填旧值的风险窗口。

配置位于 `docker/nacos/shared-redis.yaml` 的 `tj.cache`：

```yaml
tj:
  cache:
    enabled: true
    key-prefix: "tj:cache:v1:"
    default-ttl: 10m
    null-ttl: 45s
    ttl-jitter-ratio: 0.2
    rebuild-lock-wait: 2s
    rebuild-lock-lease: 10s
```

## 2. Redis Key 如何定义

### 2.1 Key 本质上是什么

Redis 可以理解成一个支持多种数据结构的 Key-Value 存储。Key 是数据在 Redis 中的标识，类似 Java `Map` 的键。

例如要缓存 ID 为 10086 的课程：

```text
Key   = course:info:10086
Value = {"id":10086,"name":"Java 基础"}
```

Redis 不需要事先注册这个 Key，也不需要像 MySQL 一样先创建表。第一次执行写入命令时即可创建对应的 Key；读取时必须使用相同的 Key。

```redis
SET course:info:10086 '{"id":10086,"name":"Java 基础"}' EX 900
GET course:info:10086
DEL course:info:10086
```

以上是原生 Redis 教学示例，未经过项目 Helper，不包含其自动前缀、序列化、加密和 TTL 抖动等处理，不应直接替代项目的读缓存组件。

Key 本身只是一个字符串（Redis 实际支持二进制安全的键），冒号 `:` 不代表 Redis 中的目录、表或层级关系，只是程序员约定的命名分隔符。

### 2.2 推荐的命名结构

Redis 没有强制规定业务 Key 必须采用什么格式。项目可统一采用以下约定：

```text
项目/命名空间:用途:版本:业务模块:数据对象:唯一标识:其他查询维度
```

实际设计不必每一段都存在，只有能够区分数据所需的部分才需要保留。对于本项目普通读缓存，可以分成两个部分：

```text
统一前缀              业务 Key
 tj:cache:v1:    +    course:info:10086
                 ↓
 tj:cache:v1:course:info:10086
```

| 部分 | 示例 | 含义 |
| :--- | :--- | :--- |
| `tj` | 项目前缀 | 区分不同应用或项目的命名空间 |
| `cache` | 数据用途 | 区分普通读缓存与其他 Redis 业务状态 |
| `v1` | 缓存版本 | 数据格式或缓存协议发生不兼容变化时，可切换命名空间 |
| `course` | 业务模块 | 课程业务 |
| `info` | 数据对象 | 课程基础信息 |
| `10086` | 唯一标识 | 课程 ID |

推荐使用小写英文、冒号分段、连字符连接复合单词；同一业务保持一致。Key 应具备稳定性和可读性，避免无意义的超长名称，也不要把手机号、密码、完整 Token 等敏感数据直接拼进 Key。

### 2.3 为什么有的 Key 有 ID，有的没有

Key 应当唯一标识要缓存的数据，而不是机械地规定每个 Key 都有 ID。

| 业务 | 业务 Key 模板 | 实际 Redis Key（读缓存） |
| :--- | :--- | :--- |
| 单个课程 | `course:info:{id}` | `tj:cache:v1:course:info:10086` |
| 单个用户公开资料 | `user:profile:{id}` | `tj:cache:v1:user:profile:20001` |
| 当前用户详情 | `user:my-info:{id}` | `tj:cache:v1:user:my-info:20001` |
| 课程目录（含练习） | `course:catalogue:{id}:{withPractice}` | `tj:cache:v1:course:catalogue:10086:true` |
| 课程目录（不含练习） | `course:catalogue:{id}:{withPractice}` | `tj:cache:v1:course:catalogue:10086:false` |
| 首页热搜 | `search:trending` | `tj:cache:v1:search:trending` |
| 支付渠道 | `trade:pay-channels` | `tj:cache:v1:trade:pay-channels` |

`{id}`、`{withPractice}` 是文档里的占位符。以课程 10086 为例，`CourseCacheKeys.courseInfo(10086L)` 得到 `course:info:10086`。课程服务把它交给 `RedisCacheHelper.getOrLoad(...)`，Helper 拼上 `tj.cache.key-prefix`，Redis 最终只收到一个完整 Key `tj:cache:v1:course:info:10086`。同一个查询再次执行时按同样的规则找到这份值。Key 表示读哪份数据，课程的名称等内容保存在 Value 中。 [课程查询](../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseServiceImpl.java#L461) · [缓存组件](../tj-common/src/main/java/com/tjxt/tjcommon/Cache/RedisCacheHelper.java#L98)

对用户 20001，`profile` 缓存按 ID 查询得到的 `UserDTO`，`my-info` 缓存登录用户自己的 `UserDetailVO`，两个方法取的数据形状不同。首页热搜和支付渠道分别缓存整份共享列表，查询没有按个人或单条记录区分，所以每份列表用一个固定 Key。 [用户查询](../tj-user/src/main/java/com/tjxt/tjuser/Service/Impl/UserServiceImpl.java) · [热搜查询](../tj-search/src/main/java/com/tjxt/tjsearch/Service/Impl/SearchServiceImpl.java#L258) · [支付渠道查询](../tj-trade/src/main/java/com/tjxt/tjtrade/Service/Impl/PayServiceImpl.java#L68)

目录的 `true` 和 `false` 表示是否查练习信息，结果可以不同。表中的 `false` 展示了 Key 怎么生成。当前课程详情只有请求带目录时才读取 `true` 版本，失效代码会同时删除 `true` 和 `false` 两个 Key。 [课程详情](../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseServiceImpl.java#L482) · [课程 Key 定义](../tj-course/src/main/java/com/tjxt/tjcourse/Constants/CourseCacheKeys.java#L56)

核心规则：**只要查询条件会改变返回结果，且该查询需要缓存，就应将有关条件纳入缓存身份。** 复杂筛选需要规范化参数后再生成 Key，避免因参数顺序不同导致同一查询产生多个 Key。本项目原则上不缓存复杂筛选结果集。

### 2.4 Java 中如何统一定义 Key

项目已经通过 `CourseCacheKeys` 集中拼装课程 Key。读取和失效调用同一个方法，写操作提交后删除的就是此前读取的那份缓存。

```java
String key = CourseCacheKeys.courseInfo(10086L);
cacheHelper.getOrLoad(key, new TypeReference<CourseFullInfoDTO>() {},
        COURSE_INFO_TTL, NULL_TTL, loader);
cacheHelper.evictAfterCommit(key);
```

上面是分别发生在读路径和写路径的调用，`loader` 代表实际的课程查询。应用填业务 Key，调试时才用完整的 Redis Key。可以在开放的本地 Redis 中用 `TYPE` 查看数据类型、用 `TTL` 查看剩余秒数。缓存启用字段加密时，`GET` 会看到以 `TJENC1:` 开头的密文。

```redis
TYPE tj:cache:v1:course:info:10086
TTL tj:cache:v1:course:info:10086
GET tj:cache:v1:course:info:10086
```

### 2.5 Key、Value、数据结构与 TTL 是四个独立概念

- Key：决定数据存在哪里、怎样找到它。
- Value：决定存什么数据。
- Redis 数据结构：决定数据如何组织及可执行哪些操作。
- TTL：决定整个 Key 什么时候过期；没有设置过期时间不代表业务数据一定不会丢失。

普通读缓存可以将对象序列化为 JSON，再使用 String 类型保存；点赞集合使用 Set，计数可以使用 String 整数，排行榜使用 Sorted Set，消息流使用 Stream。Hash 可以存储对象字段或增量映射。

| 数据结构 | 常见 Key 示例（除已给出的浏览量外，其余为命名示例） | 常见命令 |
| :--- | :--- | :--- |
| String | `course:views:10086` | `INCR`、`GET` |
| Hash | `course:views:pending` | `HINCRBY`、`HGETALL` |
| Set | `interaction:qa:likes:10086` | `SADD`、`SREM`、`SCARD` |
| Sorted Set | `learning:points:rank:202611` | `ZINCRBY`、`ZREVRANGE` |
| Stream | `learning:events:stream` | `XADD`、`XREADGROUP`、`XACK` |

同一个 Redis Key 在某一时刻对应一种数据结构，不能把一个已经保存为 String 的 Key 直接当成 Set 使用，否则可能出现 `WRONGTYPE` 错误。Key 名字本身并不决定数据结构，真正决定它的是写入命令。

普通读缓存使用统一的缓存命名空间；库存、点赞、积分榜、令牌、消息流等应按各自业务规范定义，不要因为都存放在 Redis 就统一套用 `tj:cache:v1:`、空值墓碑或自动失效策略。

### 2.6 Key 的维护和失效

- 优先按明确的 Key 精确删除；涉及多个固定查询维度时，枚举对应 Key。
- `course:category:*` 是匹配模式，不是一个会自动代表整类数据的 Key。`DEL course:category:*` 不会批量删除匹配项。
- 确需按前缀清理时，使用受控的 `SCAN MATCH` 分批遍历，再按需使用 `UNLINK` 或 `DEL`，避免在线上执行大范围 `KEYS`。并发写入期间的 SCAN 不等于一致性快照。
- 若使用 Redis Cluster，并且 Lua 或事务需要同时操作多个 Key，要考虑这些 Key 是否处在同一个哈希槽。例如 `interaction:qa:{10086}:likes` 与 `interaction:qa:{10086}:pending` 可利用相同的 hash tag；这是 Cluster 专属设计，不代表本项目当前已经采用。

普通读缓存的完整思路：先根据业务模块、数据对象及查询维度生成业务 Key，再交给统一 Helper 加前缀、序列化、设置 TTL；读写双方和失效逻辑使用同一套 Key 规则。

## 3. 当前缓存

| 业务 | key | TTL | 失效方式 |
| :--- | :--- | ---: | :--- |
| 课程基础信息 | `course:info:{id}` | 15 分钟 | 上下架、完结、删除后精确删除 |
| 课程目录 | `course:catalogue:{id}:{withPractice}` | 30 分钟 | 课程目录上架、课程删除后删除 |
| 课程教师 ID | `course:teacher-ids:{id}` | 30 分钟 | 课程教师上架、课程删除后删除 |
| 课程分类统计 | `course:category:*` | 10 分钟 | 课程或分类写操作后删除 |
| 课程评价汇总 | `course:evaluation-summary:{id}` | 5 分钟 | 新增或修改评价后删除 |
| 用户公开资料 | `user:profile:{id}` | 15 分钟 | 用户资料或手机号修改后删除 |
| 当前用户详情 | `user:my-info:{id}` | 15 分钟 | 用户资料或手机号修改后删除 |
| 首页热搜 | `search:trending` | 5 分钟 | 到期刷新 |
| 支付渠道 | `trade:pay-channels` | 5 分钟 | 到期刷新 |
| 课程报名人数 | `trade:enrollment-count:{id}` | 1 分钟 | 支付、退款、状态变化后删除 |
| 课程购买统计 | `trade:course-purchase:{id}` | 1 分钟 | 支付、退款、状态变化后删除 |
| 发放中的优惠券 | `promotion:issuing-coupon-list` | 2 分钟 | 发放、暂停、删除后删除 |

空值墓碑统一为 `45s`，适合不存在的课程、用户和目录 ID。高频且允许短暂陈旧的计数类
缓存使用更短 TTL，状态类业务不能只靠缓存保证正确性。

## 4. 不缓存的内容

- 订单、支付、退款状态及支付回调结果；
- 优惠券库存、用户领券次数和兑换码占用；
- JWT、会话、权限版本和请求签名 nonce；
- 点赞关系、积分榜等 Redis 原生业务状态；
- 分页、复杂筛选、按用户变化且更新频繁的完整结果集。

这些数据需要强一致或本身就是状态源，误用普通读缓存会把一致性问题转成业务问题。

点赞写入使用 Lua 一次完成“加入或移除用户、重新计数、更新 QA 待通知队列”，避免并发请求把旧数量最后写回。
点赞数查询仍直接使用点赞集合的 `SCARD`，不读取待通知队列。

## 5. 雪崩和穿透

雪崩防护依靠短 TTL、TTL 抖动、分布式重建锁和 Redis 故障回源。Redis 使用
`volatile-lru` 只淘汰带 TTL 的 key，保留没有 TTL 的持久业务状态；带 TTL 的令牌等业务状态仍可能被淘汰。
Redisson 采用延迟初始化，Redis 暂时不可用时服务仍可启动；缓存访问失败后按未命中回源。

穿透防护分为两层：

1. 不存在的实体写入短 TTL 空值墓碑；
2. 网关 Sentinel 继续承担异常流量限流。

课程详情查询已接入课程 ID 布隆过滤器。它把雪花 ID 先做哈希，再映射到固定大小的 Redis
Bitmap，不会按雪花 ID 的原始数值分配位图空间。过滤器只负责提前判断，命中后仍会走课程缓存
和数据库，因此误判为存在只会多一次正常查询；标准布隆过滤器对已经正确写入且未丢失位数据的元素不会产生假阴性，但重建未完成或同步遗漏等工程问题仍可能导致误拦截。

项目使用普通 `redis:7-alpine`，没有依赖 RedisBloom 模块。过滤器在课程服务启动时从正式课程表
重建，Redis 重启后会再次重建。新增或重新上架课程会同步写入过滤器，课程删除不执行删除位，
避免把布隆过滤器误当成可精确删除的集合。

## 6. 课程浏览量

公开课程详情页调用 `POST /course/v2/courses/{id}/views` 记录一次浏览。接口只做校验和计数，
不把高频浏览写入 MySQL；计数保存在 Redis 的 `course:views:{courseId}`，由 Lua 脚本原子递增。
Redis 暂时不可用时接口返回 0，不影响课程详情正常展示。用户端门户和小程序详情页各在一次页面打开时调用，
课程列表、管理端课程页面和目录查询不会增加浏览量。

课程服务每分钟把增量转入待处理 Hash，再用 `view_count = view_count + 增量` 写入 MySQL。
汇总日志与加数在同一个 MySQL 事务中提交，重复批次按 `batch_id` 跳过。只有事务成功返回后才清理 Redis 中的批次。
如果数据库已提交而 Redis 删除失败，下一轮仍能安全处理这个批次。 [汇总任务](../tj-course/src/main/java/com/tjxt/tjcourse/Processor/CourseViewFlushJob.java) · [落库事务](../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseViewFlushService.java)

剩余风险是 Redis 整体故障时所有请求都会回源。重建锁本身也依赖 Redis，无法在该场景下
继续限制数据库并发，因此还需要依赖网关限流、数据库连接池上限和容量监控。

## 7. 监控

`RedisCacheHelper` 已注册以下 Micrometer 指标：

| 指标 | 含义 |
| :--- | :--- |
| `tj.cache.access{result=hit}` | 正常值命中 |
| `tj.cache.access{result=tombstone}` | 空值墓碑命中 |
| `tj.cache.access{result=miss}` | 缓存未命中 |
| `tj.cache.load` | 实际回源次数 |
| `tj.cache.fallback` | 锁冲突或 Redis 异常后的回源 |
| `tj.cache.error` | Redis 读写、序列化或锁异常 |

新增缓存时必须同时提供精确失效策略，并在写事务提交后删除缓存。无法保证失效的读路径
应只使用短 TTL，不能永久驻留。

## 8. Redis Stream

读缓存的一个 Key 对应一份查询结果。`SET` 同一个 Key 会替换这份结果。Stream 的一个 Key 对应一串记录，`XADD` 每次都往末尾追加一条。用户 20001 再发一条回复时，可以向同一个 Stream 追加事件 `reply:124`，先前的 `reply:123` 仍然存在。这里的回复 Stream 用于演示，项目的回复积分由 RabbitMQ 投递，浏览量由第 6 节的 Hash 批次汇总。

| 名称 | 例子 | 作用 |
| :--- | :--- | :--- |
| Stream Key | `demo:learning:reply:events` | 找到整串记录 |
| 记录 ID | `1730000000000-0` | 找到这个 Stream 中的一条记录，由 Redis 在 `XADD ... *` 时生成 |
| 业务事件 ID | `reply:123` | 标识哪次回复。重发同一事件时保留它，即使新记录有新的 Redis ID |
| 消费组 | `points` | 保存一项业务的读取进度和待确认记录 |
| 消费者 | `worker-1` | 同组中的一个工作进程 |

### 8.1 追加、读取和确认

下列命令在独立测试 Redis 的交互式 `redis-cli` 中执行，适用项目使用的 Redis 7。第三条命令返回实际记录 ID，后续示例中的 `1730000000000-0` 以实际返回值为准。

```redis
XGROUP CREATE demo:learning:reply:events points 0 MKSTREAM
XGROUP CREATE demo:learning:reply:events analytics 0
XADD demo:learning:reply:events * eventId reply:123 userId 20001
XREADGROUP GROUP points worker-1 COUNT 1 BLOCK 2000 STREAMS demo:learning:reply:events >
XPENDING demo:learning:reply:events points
XACK demo:learning:reply:events points 1730000000000-0
XRANGE demo:learning:reply:events - +
```

1. `MKSTREAM` 在 Key 不存在时创建空 Stream。建组时用 `0` 会从保留的历史记录开始读，用 `$` 则从建组后的新记录开始。
2. `XREADGROUP ... >` 只读本组此前未分发的记录。没有新记录时，`BLOCK 2000` 最多等两秒。长时间阻塞读取应使用独立连接，以免占住普通 Redis 命令。
3. `worker-1` 读到记录后，Redis 把它放到 `points` 的 PEL（已交付、待确认列表）。同组的 `worker-2` 此时读不到这条新记录。另一个组 `analytics` 有独立进度，仍可读到它。
4. 业务事务提交后执行 `XACK`，从 `points` 的 PEL 清除这条记录。原记录还在 Stream 里，可以用 `XRANGE` 查看。其他组的进度不受影响。

[Redis XREADGROUP](https://redis.io/docs/latest/commands/xreadgroup/) · [Redis XACK](https://redis.io/docs/latest/commands/xack/)

### 8.2 接管卡住的记录

演练接管时，可以追加一条新记录，由 `worker-1` 读取后先跳过 `XACK`，模拟进程退出。此时 `worker-2` 照常读取 `>` 只能拿到新消息。用 `XPENDING` 查看这组积压，再用 `XAUTOCLAIM` 接管空闲时间达到 60 秒的记录。

```redis
XPENDING demo:learning:reply:events points - + 10
XAUTOCLAIM demo:learning:reply:events points worker-2 60000 0-0 COUNT 10
```

`XPENDING` 明细包含记录 ID、当前消费者、空闲毫秒数和投递次数。循环接管时用 `XAUTOCLAIM` 返回的游标继续扫描，到 `0-0` 完成本轮。原消费者仍存活但处理较慢时，也可能被接管，所以空闲阈值要覆盖正常耗时，业务依然要按 `eventId` 去重。若用同一个消费者名恢复进程，可以用 `XREADGROUP ... STREAMS <key> 0` 先找这个消费者自己的待确认记录，再切回 `>`。

如果积分事务已经提交，只差 `XACK`，接管者发现同一事件已处理，就确认这条记录。如果事务在提交前失败，接管者可重新处理。达到重试上限时，应用可把原记录 ID、事件 ID、次数和错误原因写到失败 Stream，再确认原记录。失败记录写成功与原记录确认之间可能发生宕机，因此失败记录和人工重放也要保留原事件身份。 [Redis XPENDING](https://redis.io/docs/latest/commands/xpending/) · [Redis XAUTOCLAIM](https://redis.io/docs/latest/commands/xautoclaim/)

### 8.3 保留周期与监控

`XLEN` 看 Stream 里还保留多少条记录，`XINFO GROUPS` 看各组的进度和待确认数，`XPENDING` 看已分发但仍待确认的记录。已确认记录仍计入 `XLEN`，因此长度不能直接拿来判断消费积压。

`XTRIM` 裁剪的是整条 Stream，其他消费组也会失去被裁剪的记录。Redis 7 可能裁掉仍待确认的记录正文，接管时才能发现相应条目已经丢失。为保留重试能力，裁剪点要兼顾所有消费组的进度、最老待确认记录与重放需求。可靠性还受 Redis 持久化、复制和淘汰策略影响。`XADD` 返回 ID 表示 Redis 已接收写入，是否能在故障后恢复取决于实际部署。

[Redis Streams](https://redis.io/docs/latest/develop/data-types/streams/) · [Redis XTRIM](https://redis.io/docs/latest/commands/xtrim/) · [RabbitMQ 消息重试、幂等和死信](mq.md#1510-幂等和死信重放)
