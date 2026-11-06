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
- 写操作在事务提交后删除缓存，避免回滚误删及并发回填旧值。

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

## 2. 当前缓存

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

## 3. 不缓存的内容

- 订单、支付、退款状态及支付回调结果；
- 优惠券库存、用户领券次数和兑换码占用；
- JWT、会话、权限版本和请求签名 nonce；
- 点赞关系、积分榜等 Redis 原生业务状态；
- 分页、复杂筛选、按用户变化且更新频繁的完整结果集。

这些数据需要强一致或本身就是状态源，误用普通读缓存会把一致性问题转成业务问题。

点赞写入使用 Lua 一次完成“加入或移除用户、重新计数、更新 QA 待通知队列”，避免并发请求把旧数量最后写回。
点赞数查询仍直接使用点赞集合的 `SCARD`，不读取待通知队列。

## 4. 雪崩和穿透

雪崩防护依靠短 TTL、TTL 抖动、分布式重建锁和 Redis 故障回源。Redis 使用
`volatile-lru` 只淘汰带 TTL 的 key，保留令牌、权限、库存等持久业务状态。
Redisson 采用延迟初始化，Redis 暂时不可用时服务仍可启动；缓存访问失败后按未命中回源。

穿透防护分为两层：

1. 不存在的实体写入短 TTL 空值墓碑；
2. 网关 Sentinel 继续承担异常流量限流。

课程详情查询已接入课程 ID 布隆过滤器。它把雪花 ID 先做哈希，再映射到固定大小的 Redis
Bitmap，不会按雪花 ID 的原始数值分配位图空间。过滤器只负责提前判断，命中后仍会走课程缓存
和数据库，因此误判为存在只会多一次正常查询；误判为不存在不会发生。

项目使用普通 `redis:7-alpine`，没有依赖 RedisBloom 模块。过滤器在课程服务启动时从正式课程表
重建，Redis 重启后会再次重建。新增或重新上架课程会同步写入过滤器，课程删除不执行删除位，
避免把布隆过滤器误当成可精确删除的集合。

## 课程浏览量

公开课程详情页调用 `POST /course/v2/courses/{id}/views` 记录一次浏览。接口只做校验和计数，
不把高频浏览写入 MySQL；计数保存在 Redis 的 `course:views:{courseId}`，由 Lua 脚本原子递增。
Redis 暂时不可用时接口返回 0，不影响课程详情正常展示。用户端门户和小程序详情页各在一次页面打开时调用，
课程列表、管理端课程页面和目录查询不会增加浏览量。

课程服务每分钟把变更课程转入待处理哈希，再用 `view_count = view_count + 增量` 写入 MySQL。
数据库更新成功后才删除待处理增量；Redis 或 MySQL 出错时保留增量，下一轮继续重试。

剩余风险是 Redis 整体故障时所有请求都会回源。重建锁本身也依赖 Redis，无法在该场景下
继续限制数据库并发，因此还需要依赖网关限流、数据库连接池上限和容量监控。

## 5. 监控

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
