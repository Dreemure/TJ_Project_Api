# Redis 缓存策略

> **状态**：现行
> **最后核对**：2026-12-13
> **适用**：`tj.cache` 两级缓存的 key 规划、TTL 与抖动、读写/重建流程和常见误区。

本文先说明如何使用读缓存，再用课程浏览量和领券解释 Lua、Redis Stream 与持久化。读缓存失效后可以回数据库重建，未落库的计数、库存预留和待处理消息则要考虑丢失后如何恢复。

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

`RedisCacheAutoConfiguration` 在 Redis 和 Redisson 的 Bean 注册后装配 Helper。`tj.cache.enabled=false` 时仍可注入 Helper。单条和批量查询直接调用数据源，直接查缓存会返回未命中，写入和删除缓存会跳过 Redis。这个开关只控制统一读缓存。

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

`{id}`、`{withPractice}` 是文档里的占位符。以课程 10086 为例，`CourseCacheKeys.courseInfo(10086L)` 得到 `course:info:10086`。课程服务把它交给 `RedisCacheHelper.getOrLoad(...)`，Helper 拼上 `tj.cache.key-prefix`，Redis 最终只收到一个完整 Key `tj:cache:v1:course:info:10086`。同一个查询再次执行时按同样的规则找到这份值。Key 表示读哪份数据，课程的名称等内容保存在 Value 中。 [课程查询](../../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseServiceImpl.java#L461) · [缓存组件](../../tj-common/src/main/java/com/tjxt/tjcommon/Cache/RedisCacheHelper.java#L98)

对用户 20001，`profile` 缓存按 ID 查询得到的 `UserDTO`，`my-info` 缓存登录用户自己的 `UserDetailVO`，两个方法取的数据形状不同。首页热搜和支付渠道分别缓存整份共享列表，查询没有按个人或单条记录区分，所以每份列表用一个固定 Key。 [用户查询](../../tj-user/src/main/java/com/tjxt/tjuser/Service/Impl/UserServiceImpl.java) · [热搜查询](../../tj-search/src/main/java/com/tjxt/tjsearch/Service/Impl/SearchServiceImpl.java#L258) · [支付渠道查询](../../tj-trade/src/main/java/com/tjxt/tjtrade/Service/Impl/PayServiceImpl.java#L68)

目录的 `true` 和 `false` 表示是否查练习信息，结果可以不同。表中的 `false` 展示了 Key 怎么生成。当前课程详情只有请求带目录时才读取 `true` 版本，失效代码会同时删除 `true` 和 `false` 两个 Key。 [课程详情](../../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseServiceImpl.java#L482) · [课程 Key 定义](../../tj-course/src/main/java/com/tjxt/tjcourse/Constants/CourseCacheKeys.java#L56)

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

| 数据结构 | 常见命令 | 什么时候用 |
| :--- | :--- | :--- |
| String | `SET ... EX`、`GET`、`INCR` | 保存一个值，例如 JSON 缓存或 `course:views:10086` 的浏览增量。单次自增是原子的，同一个请求重发仍可能多加一次 |
| Hash | `HSET`、`HGET`、`HINCRBY` | 单独读写多个字段，例如券的库存和截止时间，或者 `course:views:pending` 中以批次 ID 为字段的待落库浏览量 |
| List | `LPUSH`、`RPOP`、`LRANGE` | 按插入顺序保存最近消息，也可做简单队列。直接弹出后如果进程退出，需要应用自行找回任务 |
| Set | `SADD`、`SISMEMBER`、`SCARD` | 去重和判断成员，例如按用户 ID 保存点赞关系，同一用户在同一个集合里只占一条 |
| Sorted Set（ZSet） | `ZINCRBY`、`ZRANGE ... REV`、`ZREVRANK` | 给成员记分并按分数排序，例如学习积分排行榜 |
| Stream | `XADD`、`XREADGROUP`、`XACK` | 保存可追加的事件，并让消费者分组读取、确认或接管待处理记录。见 [Redis Stream](#8-redis-stream) |

[Redis 数据类型](https://redis.io/docs/latest/develop/data-types/) · [项目积分榜](../../tj-learning/src/main/java/com/tjxt/tjlearning/Service/Impl/PointsRecordServiceImpl.java)

同一个 Redis Key 在某一时刻对应一种数据结构，不能把一个已经保存为 String 的 Key 直接当成 Set 使用，否则可能出现 `WRONGTYPE` 错误。Key 名字本身并不决定数据结构，真正决定它的是写入命令。

普通读缓存使用统一的缓存命名空间；库存、点赞、积分榜、令牌、消息流等应按各自业务规范定义，不要因为都存放在 Redis 就统一套用 `tj:cache:v1:`、空值墓碑或自动失效策略。

### 2.6 Key 的维护和失效

- 优先按明确的 Key 精确删除；涉及多个固定查询维度时，枚举对应 Key。
- `course:category:*` 是匹配模式，不是一个会自动代表整类数据的 Key。`DEL course:category:*` 不会批量删除匹配项。
- 确需按前缀清理时，使用受控的 `SCAN MATCH` 分批遍历，再按需使用 `UNLINK` 或 `DEL`，避免在线上执行大范围 `KEYS`。并发写入期间的 SCAN 不等于一致性快照。
- 若使用 Redis Cluster，并且 Lua 或事务需要同时操作多个 Key，要考虑这些 Key 是否处在同一个哈希槽。例如 `interaction:qa:{10086}:likes` 与 `interaction:qa:{10086}:pending` 可利用相同的 hash tag；这是 Cluster 专属设计，不代表本项目当前已经采用。

普通读缓存的完整思路：先根据业务模块、数据对象及查询维度生成业务 Key，再交给统一 Helper 加前缀、序列化、设置 TTL；读写双方和失效逻辑使用同一套 Key 规则。

### 2.7 Redis 7 数据类型与命令示例

下面的命令可以粘贴到独立测试 Redis 的交互式 `redis-cli` 执行。使用 `demo:` 开头的新 Key，示例结果按首次执行计算。项目的部署清单使用 Redis 7。[Redis 数据类型](https://redis.io/docs/latest/develop/data-types/) · [项目部署清单](../../k8s/infra/middleware.yaml)

#### String 单值缓存与计数

```redis
SET demo:course:info:10086 '{"id":10086}' EX 60
GET demo:course:info:10086
INCR demo:course:views:10086
```

`SET key value EX seconds` 写入整个值并设置秒级过期时间，成功返回 `OK`。`GET` 取回保存的字符串，Key 已过期或不存在时返回空值。`INCR` 把整数加一并返回新值，Key 不存在时从零开始，所以上面的浏览量返回 `1`。[SET](https://redis.io/docs/latest/commands/set/) · [GET](https://redis.io/docs/latest/commands/get/) · [INCR](https://redis.io/docs/latest/commands/incr/)

#### Hash 分字段读写

```redis
HSET demo:coupon:42 stock 10 limit 1
HGET demo:coupon:42 stock
HINCRBY demo:coupon:42 stock -1
```

`HSET key field value [field value ...]` 一次设置多个字段，返回新增字段数，所以第一次返回 `2`。`HGET` 只读 `stock`，返回字符串 `10`。`HINCRBY` 按整数增减指定字段，返回扣完后的库存 `9`。业务上的限领和库存校验可以像项目一样放在 Lua 中一起执行。[HSET](https://redis.io/docs/latest/commands/hset/) · [HINCRBY](https://redis.io/docs/latest/commands/hincrby/) · [项目领券脚本](../../tj-promotion/src/main/resources/lua/receive_coupon.lua)

#### List 按顺序保存任务

```redis
LPUSH demo:jobs task-1 task-2
LRANGE demo:jobs 0 -1
RPOP demo:jobs
```

`LPUSH` 依次把元素插到左端，返回列表长度 `2`。`LRANGE key start stop` 按下标读取，两端都包含在内，`-1` 表示最后一项，所以读到 `task-2`、`task-1`。`RPOP` 从右端取出并删除 `task-1`，空列表返回空值。[LPUSH](https://redis.io/docs/latest/commands/lpush/) · [LRANGE](https://redis.io/docs/latest/commands/lrange/) · [RPOP](https://redis.io/docs/latest/commands/rpop/)

#### Set 记录点赞成员

```redis
SADD demo:reply:123:likes 20001 20002
SADD demo:reply:123:likes 20001
SISMEMBER demo:reply:123:likes 20001
SCARD demo:reply:123:likes
```

`SADD` 返回新增成员数，第一次是 `2`，重复添加返回 `0`。`SISMEMBER` 判断用户是否在集合里，存在返回 `1`。`SCARD` 返回集合大小，这里是 `2`。[SADD](https://redis.io/docs/latest/commands/sadd/) · [SISMEMBER](https://redis.io/docs/latest/commands/sismember/) · [SCARD](https://redis.io/docs/latest/commands/scard/)

#### Sorted Set 按积分排名

```redis
ZADD demo:points:rank 10 20001 20 20002
ZINCRBY demo:points:rank 15 20001
ZRANGE demo:points:rank 0 -1 REV WITHSCORES
ZREVRANK demo:points:rank 20001
```

`ZADD key score member [score member ...]` 写入成员和分数，首次返回新增成员数 `2`。`ZINCRBY key increment member` 加分后返回新分数 `25`。`ZRANGE ... REV WITHSCORES` 按分数从高到低读取并带上分数，结果依次是 `20001` 的 `25` 分和 `20002` 的 `20` 分。`ZREVRANK` 返回从 `0` 开始的排名，所以第一名返回 `0`。[ZADD](https://redis.io/docs/latest/commands/zadd/) · [ZINCRBY](https://redis.io/docs/latest/commands/zincrby/) · [ZRANGE](https://redis.io/docs/latest/commands/zrange/) · [ZREVRANK](https://redis.io/docs/latest/commands/zrevrank/)

#### Bitmap 与 Bitfield 按位存储

```redis
SETBIT demo:attendance:20001 0 1
SETBIT demo:attendance:20001 2 1
GETBIT demo:attendance:20001 1
BITCOUNT demo:attendance:20001
BITFIELD demo:packed:counts SET u8 0 5 INCRBY u8 0 2 GET u8 0
```

`SETBIT key offset value` 设置指定位置的位并返回旧值。`GETBIT` 读单个位，这里返回 `0`。`BITCOUNT` 统计值为 `1` 的位数，这里是 `2`。两组命令底层都用 String 保存位。Bitmap 可以用一位表示一天是否签到，`BITFIELD` 可以用连续多位存整数。上例的 `u8 0` 表示从第 `0` 位开始的 8 位无符号整数，三个子命令依次返回 `0`（旧值）、`7`（加完的值）、`7`（读出的值）。[SETBIT](https://redis.io/docs/latest/commands/setbit/) · [BITFIELD](https://redis.io/docs/latest/commands/bitfield/)

#### HyperLogLog 估算独立访问人数

```redis
PFADD demo:course:10086:uv 20001 20002 20001
PFCOUNT demo:course:10086:uv
```

`PFADD` 提交访问者标识，内部估算状态有变化时返回 `1`。`PFCOUNT` 返回去重人数的估算值，这个小样例得到 `2`。HyperLogLog 的用途是估算基数，点赞这类需要判断某个用户是否存在的场景可以用 Set。[PFADD](https://redis.io/docs/latest/commands/pfadd/) · [PFCOUNT](https://redis.io/docs/latest/commands/pfcount/)

#### Geospatial 查询附近地点

```redis
GEOADD demo:campuses 116.397 39.908 campus-a 116.407 39.918 campus-b
GEOSEARCH demo:campuses FROMMEMBER campus-a BYRADIUS 2 KM ASC WITHDIST
```

`GEOADD` 每个成员依次传经度、纬度、名称，首次添加返回 `2`。坐标索引底层使用 Sorted Set。`GEOSEARCH` 以 `campus-a` 为中心搜索半径 2 千米内的地点，`ASC` 按距离从近到远排序，`WITHDIST` 带上距离。结果包含作为中心点的 `campus-a` 及附近的 `campus-b`。[GEOADD](https://redis.io/docs/latest/commands/geoadd/) · [GEOSEARCH](https://redis.io/docs/latest/commands/geosearch/)

#### Stream 追加、拉取与确认

Stream 的完整可执行示例见 [8.1 追加、读取和确认](#81-追加读取和确认)，包括建组、发布事件、消费和确认。

#### 通用 Key 命令

```redis
SET demo:key:lifespan ready
TYPE demo:key:lifespan
EXPIRE demo:key:lifespan 30
TTL demo:key:lifespan
DEL demo:key:lifespan
TTL demo:key:lifespan
```

`TYPE` 返回 `string`。`EXPIRE key seconds` 给已有 Key 设置过期时间，成功返回 `1`。`TTL` 返回剩余秒数，未设过期时返回 `-1`，Key 不存在时返回 `-2`。`DEL` 返回实际删除的 Key 数，所以最后一次 `TTL` 返回 `-2`。这些命令可以用于不同类型的 Key。按模式查找时，可以用 `SCAN 0 MATCH demo:* COUNT 20` 从游标 `0` 开始扫描，随后用返回的新游标继续，直到游标回到 `0`。`COUNT` 表示每次扫描的工作量提示。[EXPIRE](https://redis.io/docs/latest/commands/expire/) · [TTL](https://redis.io/docs/latest/commands/ttl/) · [SCAN](https://redis.io/docs/latest/commands/scan/)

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

### 5.1 空值墓碑和缓存未命中

**空值墓碑表示 Key 仍在 Redis 里，业务值是 `null`。** 当一次回源查到课程不存在时，`RedisCacheHelper` 会把 `tombstone=true` 写进该课程缓存 Key 的存储内容。读到这个标记时，应用会把它当作一次缓存命中，直接返回空结果。

| 读到的状态 | 应用怎么处理 |
| :--- | :--- |
| Key 存在，缓存里有课程数据 | 命中缓存，返回课程数据。 |
| Key 存在，缓存里有 `tombstone=true` | 命中墓碑，返回空结果。 |
| Key 不存在或已过期 | 缓存未命中，进入回源流程。 |

墓碑默认保留 `45s`。这段时间内，对同一个不存在的课程 ID 重复查询可以直接在缓存中得到结果，减少查库次数。墓碑过期后，如果请求再次走到回源流程，才会重新查库。[墓碑的读写实现](../../tj-common/src/main/java/com/tjxt/tjcommon/Cache/RedisCacheHelper.java#L461) · [默认 TTL 配置](../../docker/nacos/shared-redis.yaml#L27)

## 6. 课程浏览量

公开课程详情页调用 `POST /course/v2/courses/{id}/views` 记录一次浏览。接口只做校验和计数，
不把高频浏览写入 MySQL；计数保存在 Redis 的 `course:views:{courseId}`，由 Lua 脚本原子递增。
Redis 暂时不可用时接口返回 0，不影响课程详情正常展示。用户端门户和小程序详情页各在一次页面打开时调用，
课程列表、管理端课程页面和目录查询不会增加浏览量。

课程服务每分钟把增量转入待处理 Hash，再用 `view_count = view_count + 增量` 写入 MySQL。
汇总日志与加数在同一个 MySQL 事务中提交，重复批次按 `batch_id` 跳过。只有事务成功返回后才清理 Redis 中的批次。
如果数据库已提交而 Redis 删除失败，下一轮仍能安全处理这个批次。 [汇总任务](../../tj-course/src/main/java/com/tjxt/tjcourse/Processor/CourseViewFlushJob.java) · [落库事务](../../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseViewFlushService.java)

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
| 记录 ID | `1730000000000-0` | 找到这个 Stream 中的一条记录，一般不手写，指定为*由 Redis 在 `XADD ... *` 时生成 |
| 业务事件 ID | `reply:123` | 标识哪次回复。重发同一事件时保留它，即使新记录有新的 Redis ID |
| 消费组 | `points` | 保存一项业务的读取进度和待确认记录 |
| 消费者 | `worker-1` | 同组中的一个工作进程 |

### 8.1 追加、读取和确认

在独立测试 Redis 的交互式 `redis-cli` 中按顺序执行。第一行重置此示例专用的 Stream，方便反复练习。示例指定记录 ID `1-0`，后续命令可以直接粘贴执行。业务发布通常用 `*` 让 Redis 生成 ID。

```redis
DEL demo:learning:reply:events
XGROUP CREATE demo:learning:reply:events points 0 MKSTREAM
XGROUP CREATE demo:learning:reply:events analytics 0
XADD demo:learning:reply:events 1-0 eventId reply:123 userId 20001
XREADGROUP GROUP points worker-1 COUNT 1 BLOCK 2000 STREAMS demo:learning:reply:events >
XPENDING demo:learning:reply:events points
XACK demo:learning:reply:events points 1-0
XPENDING demo:learning:reply:events points
XRANGE demo:learning:reply:events - +
```

先串一条最常用的链路：`XGROUP CREATE` 建组定起点，`XADD` 追加记录，`XREADGROUP` 组员领取，`XPENDING` 查未确认，`XACK` 签收，`XRANGE` 回看。下表把这条链路和正文里出现的其余常用命令（组管理、接管、裁剪、监控）一起收齐，查参数时看这里。

| 命令 | 作用 | 参数与返回 |
| :--- | :--- | :--- |
| `XGROUP CREATE` | 在 Stream 上建一个消费组。每个组各存一份读取进度和待确认列表，同一条记录可以被多个组分头消费。 | 依次传 Stream Key、组名、起始 ID。`0` 从保留的历史开始读，`$` 从建组后的新记录开始。`MKSTREAM` 在 Key 不存在时建空 Stream，建组成功返回 `OK`。 |
| `XGROUP DESTROY` | 删除整个消费组：组进度与该组的待确认列表一起消失，Stream 和记录本身不受影响。 | 传 Key 和组名；返回被删除的组数。 |
| `XGROUP SETID` | 改组的读取起点（`last-delivered-id`），用于按新起点重放或跳过历史。 | 传 Key、组名和新的 ID；组内 `lag` 与 `entries-read` 随新起点重算，推算不了时为 `null`（见 §8.3）。 |
| `XGROUP CREATECONSUMER` | 预先注册消费者名，不读取任何消息；空组也能在 `XINFO CONSUMERS` 里看到成员。 | 传 Key、组名、消费者名；新建返回 `1`，已存在返回 `0`。 |
| `XADD` | 往 Stream 末尾追加一条记录，把事件交给消费端异步处理。 | 依次传 Key、记录 ID、字段和值。`*` 让 Redis 生成 ID。可带 `MAXLEN ~ N` 追加时顺手裁剪（近似裁剪，等价于 `XTRIM`）。 |
| `XREADGROUP` | 消费者以组员身份领走本组尚未分发的记录，等处理完再签收。 | `GROUP points worker-1` 指定组和消费者。`COUNT 1` 最多读一条。`BLOCK 2000` 无新记录时最多等 2000 毫秒。`STREAMS` 后跟 Key 和读取位置，`>` 表示读本组尚未分发的新记录。读到的记录进入 PEL；带 `NOACK` 时不进 PEL，读取即视为已确认（允许偶发丢失的统计类场景）。长时间阻塞读取用独立连接。 |
| `XPENDING` | 查看本组已经领走但还没确认的记录，用来发现卡住的消费者和积压。 | `XPENDING key group` 给摘要；加 `- + 10` 给明细（ID、消费者、空闲毫秒、投递次数）；`IDLE 60000` 只列空闲超过 60 秒的记录，末尾可加消费者名过滤。 |
| `XACK` | 业务处理成功后签收，把记录从该组的待确认列表移除。 | 传 Key、组名和记录 ID；返回实际移除的条数。真实消费时等业务事务提交后再执行。其他组继续按自己的进度读取。 |
| `XAUTOCLAIM` | 把空闲超过阈值的待确认记录接管给新消费者（换持有者，仍是待确认），用于消费者崩溃后的恢复。 | `XAUTOCLAIM key group consumer min-idle-time start COUNT 10`，一般从 `0-0` 开始；返回新游标和记录（Redis 7.0 起还返回被删除的 ID 列表）。循环用返回游标继续扫，到 `0-0` 完成本轮。 |
| `XCLAIM` | 精确接管指定 ID 的记录，可带 `IDLE` / `JUSTID` / `FORCE` 等参数；一般场景用 `XAUTOCLAIM` 更方便。 | 传 Key、组、新消费者、最小空闲毫秒和记录 ID 列表；被占用而未超时的记录会被跳过。 |
| `XTRIM` | 按长度或最小 ID 裁剪 Stream：`MAXLEN ~ N` 保留约 N 条，`MINID ~ ID` 只留 ID 之后的部分。 | 传 Key 和策略。只删正文，不清理 PEL；其他消费组也会失去被裁掉的记录。 |
| `XDEL` | 按 ID 删除指定记录，不影响组进度与 PEL。 | 传 Key 和若干记录 ID，返回删除条数。待确认记录的正文删掉后，再读出内容为 `nil`。 |
| `XLEN` | 当前保留的记录条数，不是积压；积压看各组 `lag` 与 `pending`。 | 传 Key，返回整数。签收不会减少它，`XTRIM` / `XDEL` 才会。 |
| `XRANGE` | 不经过消费组，直接按 ID 区间读取保留的记录，用于排查和回放。 | 传 Key、起始和结束 ID；`-` 和 `+` 表示最早到最晚，所以仍能查到已经确认的记录。 |
| `XREVRANGE` | 同 `XRANGE`，但倒序返回，适合直接看最近几条。 | 传 Key、结束和起始 ID（注意顺序），`+ -` 表示最新到最早，可带 `COUNT`。 |
| `XREAD` | 不经消费组直接读 Stream：无 PEL、无确认语义，适合演示和调试。 | 传 `COUNT` / `BLOCK` 和 `STREAMS key ID`；ID 用 `0` 从头读，`$` 只读新记录。 |
| `XINFO` | 监控：`XINFO STREAM` 看长度、首尾和累计写入；`XINFO GROUPS` 看各组 `last-delivered-id`、`lag`、`pending`；`XINFO CONSUMERS` 看组内消费者空闲情况。 | 传子命令与 Key：`XINFO STREAM key`、`XINFO GROUPS key`、`XINFO CONSUMERS key group`。 |
| `XSETID` | 直接设置 Stream 的 `last-generated-id`（可带 `ENTRIESADDED` / `MAXDELETEDID`），只在迁移或对齐 ID 时使用，日常不要碰。 | 传 Key 和新 ID。 |

[XGROUP CREATE](https://redis.io/docs/latest/commands/xgroup-create/) · [XGROUP DESTROY](https://redis.io/docs/latest/commands/xgroup-destroy/) · [XGROUP SETID](https://redis.io/docs/latest/commands/xgroup-setid/) · [XGROUP CREATECONSUMER](https://redis.io/docs/latest/commands/xgroup-createconsumer/) · [XADD](https://redis.io/docs/latest/commands/xadd/) · [XREADGROUP](https://redis.io/docs/latest/commands/xreadgroup/) · [XPENDING](https://redis.io/docs/latest/commands/xpending/) · [XACK](https://redis.io/docs/latest/commands/xack/) · [XAUTOCLAIM](https://redis.io/docs/latest/commands/xautoclaim/) · [XCLAIM](https://redis.io/docs/latest/commands/xclaim/) · [XTRIM](https://redis.io/docs/latest/commands/xtrim/) · [XDEL](https://redis.io/docs/latest/commands/xdel/) · [XLEN](https://redis.io/docs/latest/commands/xlen/) · [XRANGE](https://redis.io/docs/latest/commands/xrange/) · [XREVRANGE](https://redis.io/docs/latest/commands/xrevrange/) · [XREAD](https://redis.io/docs/latest/commands/xread/) · [XINFO](https://redis.io/docs/latest/commands/xinfo-stream/) · [XSETID](https://redis.io/docs/latest/commands/xsetid/)

补充演练：把速查表里新增的命令从上文状态接着跑一遍（可整段粘贴；`XCLAIM`/`XAUTOCLAIM` 的最小空闲时间传 `0` 只为演示，生产按业务耗时设置）。

```redis
XLEN demo:learning:reply:events
XINFO STREAM demo:learning:reply:events
XINFO GROUPS demo:learning:reply:events
XINFO CONSUMERS demo:learning:reply:events points
XRANGE demo:learning:reply:events - +
XREVRANGE demo:learning:reply:events + - COUNT 1
XREAD COUNT 5 STREAMS demo:learning:reply:events 0
XADD demo:learning:reply:events 2-0 eventId reply:456 userId 20002
XREADGROUP GROUP points worker-1 COUNT 1 STREAMS demo:learning:reply:events >
XPENDING demo:learning:reply:events points
XPENDING demo:learning:reply:events points IDLE 60000 - + 10
XCLAIM demo:learning:reply:events points worker-2 0 2-0
XAUTOCLAIM demo:learning:reply:events points worker-3 0 0-0 COUNT 10
XACK demo:learning:reply:events points 2-0
XGROUP SETID demo:learning:reply:events points 1-0
XGROUP CREATECONSUMER demo:learning:reply:events analytics worker-4
XGROUP DESTROY demo:learning:reply:events analytics
XADD demo:learning:reply:events MAXLEN ~ 1000 3-0 eventId reply:789 userId 20003
XTRIM demo:learning:reply:events MAXLEN ~ 1000
XDEL demo:learning:reply:events 1-0
XSETID demo:learning:reply:events 3-0
```

### 8.2 接管卡住的记录

演练接管时，可以追加一条新记录，由 `worker-1` 读取后先跳过 `XACK`，模拟进程退出。此时 `worker-2` 照常读取 `>` 只能拿到新消息。用 `XPENDING` 查看这组积压，再用 `XAUTOCLAIM` 接管空闲时间达到 60 秒的记录。

```redis
XPENDING demo:learning:reply:events points - + 10
XAUTOCLAIM demo:learning:reply:events points worker-2 60000 0-0 COUNT 10
```

`XPENDING` 明细包含记录 ID、当前消费者、空闲毫秒数和投递次数。循环接管时用 `XAUTOCLAIM` 返回的游标继续扫描，到 `0-0` 完成本轮。原消费者仍存活但处理较慢时，也可能被接管，所以空闲阈值要覆盖正常耗时，业务依然要按 `eventId` 去重。若用同一个消费者名恢复进程，可以用 `XREADGROUP ... STREAMS <key> 0` 先找这个消费者自己的待确认记录，再切回 `>`。

如果积分事务已经提交，只差 `XACK`，接管者发现同一事件已处理，就确认这条记录。如果事务在提交前失败，接管者可重新处理。达到重试上限时，应用可把原记录 ID、事件 ID、次数和错误原因写到失败 Stream，再确认原记录。失败记录写成功与原记录确认之间可能发生宕机，因此失败记录和人工重放也要保留原事件身份。 [Redis XPENDING](https://redis.io/docs/latest/commands/xpending/) · [Redis XAUTOCLAIM](https://redis.io/docs/latest/commands/xautoclaim/)

### 8.3 记录状态、保留与监控

一条记录只保存 ID 和字段值，本身不记录是否被读过。读取进度和待确认记录属于消费组，同一条记录在每个组里各有一份状态。

```text
XADD                XREADGROUP >               XACK
 │                       │                       │
 ▼                       ▼                       ▼
未投递 ───────────▶ 待确认(PEL) ───────────▶ 已确认
                       │  ▲
                       │  └── XAUTOCLAIM 更换持有者，仍待确认
                       └── 正文被 XTRIM 或 XDEL 删除，PEL 保留 ID
```

| 状态 | 判定 | 进入 | 离开 | 查看 |
| :--- | :--- | :--- | :--- | :--- |
| 未投递 | 记录 ID 大于组的 `last-delivered-id` | 追加记录；或建组时起点为 `0` | `XREADGROUP ... >` | `XINFO GROUPS` 的 `lag` |
| 待确认 | 在组的 PEL 中 | `XREADGROUP ... >` 首次投递 | `XACK`；或被 `XAUTOCLAIM` 接管，接管不改变待确认状态 | `XPENDING` |
| 已确认 | 不在 PEL 中 | `XACK` | 不会自动退回，重放需要重新追加或调整组进度 | `XPENDING` 计数减少 |
| 正文缺失 | PEL 中有记录 ID，读出内容为 `nil` | 未确认的记录被 `XTRIM` 或 `XDEL` 删除 | `XACK` 丢弃，或由 `XAUTOCLAIM` 清理并报告 | `XPENDING` 与 `XRANGE` 对照 |

`XREADGROUP` 带 `NOACK` 时读取后不写入 PEL，记录直接视为已确认，适用于允许偶发丢失的场景。

同一条记录在 `points` 组确认后，`analytics` 组可能仍处于未投递状态。已确认记录继续保留在 Stream 中，直到 `XTRIM` 或 `XDEL` 移除，所以 `XLEN` 统计的是保留条数，不是积压；积压看各组 `lag` 与 `pending`。

`XINFO STREAM` 返回 `length`、`entries-added`、`last-generated-id`、`max-deleted-entry-id` 以及首尾记录。`length` 是当前保留条数，`entries-added` 是累计写入条数，记录被删光后 Key 仍然存在，`last-generated-id` 不回退。`XINFO GROUPS` 返回各组的 `last-delivered-id`、`entries-read`、`lag` 和 `pending`。`lag` 等于 `entries-added` 减去 `entries-read`；组被创建或设置到任意 ID、或区间内有记录被删除时无法推算，返回 `null`，消费者追平后恢复。`XINFO CONSUMERS` 返回每个消费者的待确认条数、空闲时间和不活跃时长。消费者长时间不处理不会自动消失，其 PEL 仍占用记录，需要用 `XAUTOCLAIM` 接管。

三个容易忽略的细节：

- `XACK` 只清理当前组的 PEL，不删除记录，也不影响其他组。
- `XDEL` 和 `XTRIM` 不清理 PEL。正文删除后待确认记录的 ID 仍在，读出内容为 `nil`，接管时才能发现；需要保留重试能力时，应先确认再裁剪，或接受这部分记录不可重放。
- 用 `XREADGROUP ... STREAMS <key> 0` 重读自己的待确认记录会增加投递次数并刷新投递时间，只查看内容应使用 `XRANGE`。

`XTRIM` 裁剪的是整条 Stream，其他消费组也会失去被裁剪的记录。裁剪点要兼顾所有消费组的进度、最老待确认记录与重放需求。可靠性还受 Redis 持久化、复制和淘汰策略影响。`XADD` 返回 ID 表示 Redis 已接收写入，是否能在故障后恢复取决于实际部署。

[Redis Streams](https://redis.io/docs/latest/develop/data-types/streams/) · [Redis XINFO STREAM](https://redis.io/docs/latest/commands/xinfo-stream/) · [Redis XINFO GROUPS](https://redis.io/docs/latest/commands/xinfo-groups/) · [Redis XTRIM](https://redis.io/docs/latest/commands/xtrim/) · [RabbitMQ 消息重试、幂等和死信](mq.md#1510-幂等和死信重放)

### 8.4 用领券串起 Stream 和 RabbitMQ

高峰时入口先限流，Redis 再筛掉库存不足或超出限领次数的请求。通过校验的请求进入队列，由消费者按数据库能承受的速度处理。**Redis 预扣成功表示拿到预留名额，MySQL 提交了用户券才表示发券完成。**

```text
项目当前
领券请求 → Lua 校验并预扣 → Java 发布到 RabbitMQ → 促销消费者 → MySQL 落库

教学方案一
领券请求 → 同一段 Lua 校验、预扣、XADD → 工作进程拉取 → MySQL 提交 → XACK

教学方案二
同一段 Lua 预扣、XADD → 转发进程读取 Stream → RabbitMQ → 各业务消费者
```

在项目当前链路里，普通领券先执行 Lua，再通过 `couponReceive-out-0` 发布到 `promotion.topic`，路由键为 `coupon.receive`。消费端在同一个 MySQL 事务里增加已发放量并创建用户券。`WHERE id = ? AND issue_num < total_num` 防止超过总量，同一事件是否已经发过券需要单独去重。Lua 返回后、消息发布成功前，进程可能退出并留下未落库的预留。 [领券服务](../../tj-promotion/src/main/java/com/tjxt/tjpromotion/Service/Impl/UserCouponServiceImpl.java) · [消息配置](../../docker/nacos/promotion-service.yaml) · [库存 SQL](../../tj-promotion/src/main/java/com/tjxt/tjpromotion/Mapper/CouponMapper.java)

教学方案一把预扣和 `XADD` 放在同一段脚本，避免应用在两个 Redis 调用之间退出。脚本中途报错时，已经完成的写入仍可能保留，详见 [Lua 的执行边界](#91-lua-原子执行到哪里为止)。消费者用 `XREADGROUP` 拉取，数据库提交后才 `XACK`。如果提交成功后进程退出，接管者仍会收到这条记录。可以在同一个数据库事务里用 `eventId` 的唯一记录去重，并写入用户券。最终发券失败时，需要按预留记录核对，再决定是否释放名额。

教学方案二适用于入口需要把 Redis 预扣和事件写在一起，下游又需要靠 RabbitMQ 把事件路由给不同业务的情况。转发进程保留原来的 `eventId`，同时开启发布确认和不可路由退回。收到 RabbitMQ 的确认且消息未被退回，才 `XACK` 原 Stream 记录。发布成功后、`XACK` 前如果进程退出，接管后可能再次发布。下游消费者按同一 `eventId` 去重，等自己的数据库事务提交后才向 RabbitMQ 发送 Consumer ACK。单个后台消费者直接读 Stream 已能完成任务时，接入 RabbitMQ 会多一次交付和恢复。 [RabbitMQ 发布确认与消费确认](https://www.rabbitmq.com/docs/confirms) · [消息文档中的配合方式](mq.md#164-如何与-rabbitmq--outbox-配合而不是无意义地叠加)

| 同一步在处理什么 | Redis Stream | 项目使用的 RabbitMQ |
| :--- | :--- | :--- |
| 收到消息 | 进程用 `XREADGROUP` 拉取，可阻塞等待 | 队列向注册的消费者主动投递 |
| 确认处理完成 | `XACK` 清除当前组的待确认记录，原记录可以继续保留 | Consumer ACK 确认该队列中的投递，队列可以移除这条消息 |
| 处理进程退出 | 记录留在待确认列表，由工作进程用 `XAUTOCLAIM` 接管 | 连接或通道关闭后，未确认的消息重新入队 |
| 一直处理失败 | 应用限制重试，写失败 Stream 后再确认原记录 | 按队列和框架配置进入死信流程 |

## 9. Lua 原子性与并发更新

### 9.1 Lua 原子执行到哪里为止

只剩一份库存时，如果 A、B 分开执行 `GET` 和 `DECR`，两人可以先后读到 `1`，然后各自扣减一次。单条 `DECR` 的原子性只覆盖自减本身。把读取、校验与扣减放在一段 Lua 里后，同一个 Redis 实例会先运行完 A 的脚本，B 才能读取并看到库存已经为 `0`。脚本期间其他命令需要等待，所以适合做少量 Key 的读写。 [Redis Lua 脚本](https://redis.io/docs/latest/develop/programmability/eval-intro/)

**原子执行保证中间没有其他客户端命令插进来。脚本报错或提前返回时，前面已经成功的写入会保留。** 例如先扣库存，再向类型有误的 Key 执行 `XADD`，会因 `WRONGTYPE` 退出并留下已经扣减的库存。可以在第一次写入前完成库存、参数和 Key 类型等检查，并通过预留记录处理仍可能出现的失败。项目领券脚本先用 `HINCRBY` 增加用户计数，再判断是否超限。返回超限时，库存没有扣，用户计数已经增加。这是脚本写入顺序带来的结果。 [Redis Lua 错误处理](https://redis.io/docs/latest/develop/programmability/lua-api/#rediscallcommand-arg) · [领券脚本](../../tj-promotion/src/main/resources/lua/receive_coupon.lua)

课程浏览量脚本把计数增加和标记待汇总课程放在一起，汇总脚本再把增量转到待处理 Hash。Redis 内的原子执行与 MySQL 落库分别完成。数据库按 `batch_id` 去重，解决的是「数据库已经提交，Redis 还没清理」时重复汇总的问题。 [浏览量脚本](../../tj-course/src/main/java/com/tjxt/tjcourse/Utils/CourseViewCounter.java) · [汇总事务](../../tj-course/src/main/java/com/tjxt/tjcourse/Service/Impl/CourseViewFlushService.java)

### 9.2 乐观锁、悲观锁与条件更新

| 方式 | 如何处理两个并发请求 | 例子 |
| :--- | :--- | :--- |
| MySQL 乐观锁 | 读取 `version`，更新时核对旧版本并加一。后写入的人遇到版本冲突时重新读取，再决定是否提交 | 项目为课程实体声明了 `@Version`，MyBatis-Plus 注册了乐观锁插件 |
| MySQL 悲观锁 | 短事务中先用 `SELECT ... FOR UPDATE` 锁定目标行，读完状态后更新，其他事务修改这行要等锁释放 | 需要先读取当前状态，再完成一组依赖它的写入 |
| MySQL 条件更新 | 一条 `UPDATE` 在满足条件时增减，例如 `WHERE id = ? AND num > 0` | 库存防超扣，省去应用先查库存的一次往返 |
| Redis 乐观控制 | 先 `WATCH`，再读 Key，通过 `MULTI` / `EXEC` 提交。如果期间 Key 变了，`EXEC` 取消这批命令 | 条件判断放在客户端时，冲突后重读并有限重试 |

影响行数为 `0` 表示没有记录满足本次条件，也可能是记录不存在或库存不足。乐观锁在数据库执行更新语句时检查版本，更新本身仍可能等待行锁。选哪种方式主要看同一条记录的冲突频率、事务持锁时间，以及重试成本。库存规则简单时，优先考虑一条带条件的更新。 [课程实体](../../tj-course/src/main/java/com/tjxt/tjcourse/Entity/Course.java) · [MyBatis-Plus 配置](../../tj-common/src/main/java/com/tjxt/tjcommon/Autoconfigure/Mybatis/MybatisPlusConfig.java) · [MySQL 锁定读](https://dev.mysql.com/doc/refman/8.4/en/innodb-locking-reads.html) · [Redis 事务与 WATCH](https://redis.io/docs/latest/develop/using-commands/transactions/)

### 9.3 用两个连接练习 WATCH 和事务

`WATCH key [key ...]` 从当前连接监视指定 Key 的变化，其他连接仍可以读写这些 Key。`MULTI` 开始事务，把后续命令放入待执行列表，每条命令返回 `QUEUED`。`EXEC` 在执行前检查被监视的 Key。没有变化时按顺序执行并返回每条命令的结果，有变化时返回空值，队列里的命令全部取消。`DISCARD` 可以主动取消已排队的命令，`UNWATCH` 可以清除当前连接的监视。执行 `EXEC` 或 `DISCARD` 后，当前连接的监视也会清除。[Redis 事务](https://redis.io/docs/latest/develop/using-commands/transactions/) · [WATCH](https://redis.io/docs/latest/commands/watch/)

打开两个连接到同一个测试 Redis 的 `redis-cli`。先在终端 A 设置库存为 `1`，监视后读库存。读到 `1` 时准备扣减，但此时先停在 `DECR`，等终端 B 改库存。

```redis
SET demo:coupon:stock:watch 1
WATCH demo:coupon:stock:watch
GET demo:coupon:stock:watch
MULTI
DECR demo:coupon:stock:watch
```

在终端 B 把库存改成 `0`，模拟另一个请求抢先用掉名额。

```redis
SET demo:coupon:stock:watch 0
```

回到终端 A 提交并查询。

```redis
EXEC
GET demo:coupon:stock:watch
```

`EXEC` 返回空值，`GET` 仍读到 `0`。跳过终端 B 的更新再完整演练一遍，`EXEC` 会返回包含 `0` 的结果列表，表示 `DECR` 成功把库存从 `1` 扣到 `0`。应用遇到冲突时，要用同一个连接重新执行 `WATCH`、读取库存并判断是否还有名额，再决定是否重试。

监视冲突会取消整批命令。若 `EXEC` 已开始执行，某条命令因类型不匹配等原因出错，其他有效命令仍会执行，已完成的写入也会保留。[Redis 事务错误处理](https://redis.io/docs/latest/develop/using-commands/transactions/)

## 10. Redis 重启后能恢复什么

| 方式 | 如何恢复 | 代价与可能丢失的数据 |
| :--- | :--- | :--- |
| RDB 快照 | 加载某一时刻的数据快照 | 最后一次成功快照之后的写入。生成快照也会消耗内存和 I/O |
| AOF 日志 | 追加写入记录，重启时用 AOF 恢复 | 尚未同步到磁盘的写入。`appendfsync everysec` 通常约每秒同步一次，故障时可能丢失近期写入，实际窗口受磁盘和故障情况影响 |
| AOF 混合格式 | 重写 AOF 时把现有数据写成 RDB 格式的基线，后续继续追加增量。恢复时加载基线，再重放增量 | 增量仍受 AOF 同步策略约束。混合格式主要减少文件体积和恢复时需要重放的命令 |

项目的 Kubernetes 清单为 Java 服务和 BFF 的两套 Redis 分别开启 AOF，并挂载独立持久卷。Pod 重建时可从原卷恢复。卷故障、Key 过期或淘汰仍需按各业务处理。普通读缓存可回源重建，尚未写进 MySQL 的浏览增量和未消费的 Stream 事件，则取决于 Redis 能恢复到什么时点。 [Redis 持久化](https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/) · [项目 Redis 部署清单](../../k8s/infra/middleware.yaml)

### 10.1 RDB 快照能恢复到什么时候

RDB 是 Redis 的快照持久化方式。它把某一时刻的内存数据保存为二进制文件，默认文件名是 `dump.rdb`。Redis 使用这份文件恢复时，会加载快照中记录的数据。

例如，Redis 在 10:00 生成快照，10:05 又收到新的课程浏览量增量，10:10 宕机。如果只能从 10:00 的 RDB 恢复，10:05 写入的增量就无法从这份文件找回。

Redis 可以按 `save` 配置自动生成快照。也可以在测试环境用 `BGSAVE` 手动启动后台保存。命令返回时保存可能仍在进行，可以用 `INFO persistence` 查看后台保存进度和结果。[Redis 持久化](https://redis.io/docs/latest/operate/oss_and_stack/management/persistence/) · [BGSAVE](https://redis.io/docs/latest/commands/bgsave/)
