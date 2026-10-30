package com.tjxt.tjremark.Constants;

/**
 * 点赞业务用到的 Redis key 前缀。
 *
 * <p><b>为什么是两个 key 而不是一个</b>：点赞的写入与"点赞数通知"是**两个不同的读模型**：</p>
 * <ul>
 *   <li>{@link #LIKES_BIZ_TYPE_KEY_PREFIX}：{@code Set}，存"某个业务对象被哪些用户点了赞"。
 *       判断"我有没有点过"只需 {@code SISMEMBER}，取消点赞只需 {@code SREM}，
 *       天然幂等（重复点赞不会把人数算多）—— 这是用 Set 而不是计数器自增的根本原因。
 *       ★ 它同时是**点赞数的唯一查询源**：{@code SCARD} 就是当前真实点赞数
 *       （见 {@link #bizLikedKey(String, Long)} 与 {@code LikedRecordServiceRedisImpl#getLikedTimes}）。</li>
 *   <li>{@link #LIKES_TIMES_KEY_PREFIX}：{@code ZSet}，**待通知的增量队列**，不是点赞数存储。
 *       写入方把"变化过的"对象连同当前点赞数塞进来，定时任务用 {@code ZPOPMIN} 批量取走
 *       （**取走即删除**）发给业务方，因此里面只剩"还没通知出去"的增量，
 *       避免每轮定时任务全量扫库。
 *       ★ 正因为取走即删，它<b>绝不能</b>被当成"当前点赞数"来查：已通知过的对象在这里必然消失，
 *       查到的会是 0。点赞数请查 {@link #LIKES_BIZ_TYPE_KEY_PREFIX} 的 {@code SCARD}。</li>
 * </ul>
 *
 * <h3>★ 点赞集合的 key 必须带 bizType</h3>
 * <p>本项目的点赞集合<b>只有一种</b>结构：{@code likes:set:biz:type:{bizType}:{bizId}}。</p>
 * <p><b>为什么 key 里必须有 bizType</b>：{@code bizId} 由各业务自己发号，QA 的 id 与 NOTE 的 id
 * 完全可能相等。集合若不含业务类型，两者就会共用同一个 Set，查"我点过赞吗"必然误判
 * （{@code GET /v2/likes/list} 的原始 bug：某个笔记 id 恰好等于某个问题 id 时误亮）。
 * 把 bizType 提升为 key 的一段之后，同号不同类的记录落在两个互不相干的集合里，
 * 从数据结构上根除这类误判。</p>
 * <p>为什么中间多一个 {@code type} 字面段（而不是直接 {@code likes:set:biz:{bizType}:{bizId}}）：
 * 一是与已有的 {@code likes:times:type:{bizType}} 保持对称，二是扫描/运维时
 * {@code likes:set:biz:type:*} 一眼就能看出这是"类型化"的 key。</p>
 *
 * <h3>★ 不存在兼容分支，也不需要迁移</h3>
 * <p><b>本项目是全新环境</b>：Redis 里从来没有过"不含 bizType"的旧结构点赞集合
 * （{@code likes:set:biz:{bizId}}）。因此代码里<b>没有、也不应该有</b>读旧 key 的降级分支 ——
 * 既没有存量数据要照顾，保留那种分支又等于给"不分类查询"这个 bug 留了一条路。
 * 同理，既然从来没有旧数据，就<b>不需要迁移脚本</b>，也不存在"旧 key 没有 TTL 变成孤儿数据"的问题。</p>
 * <p>也刻意不做"双读兼容"（读新 key 失败再读旧 key）：那会让服务长期背着两套 key 结构，
 * 而合并出来的结果依旧是错的（不含类型的集合无法按类型过滤）。</p>
 */
public interface RedisConstants {
    /**
     * 按业务类型隔离的点赞用户集合（<b>唯一结构</b>）：
     * {@code likes:set:biz:type:{bizType}:{bizId}} → Set(userId)。
     *
     * <p><b>★ 它也是点赞数的唯一查询源</b>：{@code SCARD} 得到的就是"当前有多少人赞过"，
     * 精确且权威（不是缓存、不是增量），与 {@link #LIKES_TIMES_KEY_PREFIX} 那个
     * "取走即删"的待通知队列互不影响。</p>
     */
    String LIKES_BIZ_TYPE_KEY_PREFIX = "likes:set:biz:type:";
    /**
     * 按业务类型分桶的点赞数<b>待通知增量队列</b>（不是"点赞数存储"）：
     * {@code likes:times:type:{bizType}} → ZSet(bizId, 点赞数)。
     *
     * <p><b>★ 它的语义是"写进去为了通知，不是为了查询"</b>：</p>
     * <ul>
     *   <li>写入方：{@code addLikeRecord}，点赞/取消点赞成功后把 (bizId, 当前点赞数) 塞进来
     *       —— 但<b>只对 {@code LikeBizType.NOTIFIABLE} 里的类型</b>写（当前只有 QA）。
     *       没有消费端的类型（如 NOTE）绝不能写：没人用 {@code ZPOPMIN} 取走，
     *       这个 key 就会只增不减、无界增长；而 NOTE 的点赞数本来就走点赞集合的 SCARD 实时查；</li>
     *   <li>消费方：定时任务 {@code readLikedTimesAndSendMessage} 用 {@code ZPOPMIN} 批量取走并发 MQ，
     *       <b>取走即删除</b>（POPMIN 是原子操作，多实例并发时同一条只会被一个实例取走）。</li>
     * </ul>
     * <p>写入范围与读取范围必须完全一致（都以 {@code NOTIFIABLE} 为准）：少写 = 业务方收不到通知，
     * 多写 = 队列只增不减（NOTE 曾经如此）。而 MQ 那一侧的约束更硬：
     * 一个 SCSt 绑定名只有一条 routingKey（{@code likeRecord-out-0} → {@code QA.times.changed}），
     * 所以即使把 NOTE 取出来发出去，消费端也会拿 note id 去 update {@code interaction_reply} —— 0 行更新。</p>
     * <p>因此里面只剩"还没通知给业务方"的对象：<b>已经通知过的对象必然不在里面</b>。
     * 谁把它当"当前点赞数"来 {@code ZSCORE} 查询，就会在定时任务真正被调度之后查到 0
     * （只有用户再次点赞才会重新写回）—— 典型的"任务不跑时看着正常、一跑就错"。</p>
     *
     * <p><b>查点赞数请用 {@link #LIKES_BIZ_TYPE_KEY_PREFIX} 的 {@code SCARD}</b>：
     * 点赞集合 {@code likes:set:biz:type:{bizType}:{bizId}} 是永久且权威的（SADD/SREM 维护），
     * 它的基数就是当前真实点赞数，与这里的"取走即删"互不影响（见
     * {@code LikedRecordServiceRedisImpl#getLikedTimes}）。</p>
     *
     * <p>它存在的意义只有一个：把"点赞数变化"攒批发给业务方，而不是每次点赞发一条 MQ
     * （热门对象每秒可能几十次点赞）。</p>
     */
    String LIKES_TIMES_KEY_PREFIX = "likes:times:type:";

    /**
     * 拼"某个业务对象的点赞用户集合"的 key（读、写、查询点赞数三条路径共用，避免 key 格式在两处漂移）。
     *
     * <p>用法三种，都是同一个 key：{@code SISMEMBER} 判断"我点过赞吗"（{@code isBizLiked}）、
     * {@code SADD}/{@code SREM} 点赞与取消（{@code like}/{@code unlike}）、
     * {@code SCARD} 取当前点赞数（{@code getLikedTimes}）。<b>三条路径必须用同一个拼法</b>，
     * 否则会出现"写进去 3 个、查出来 0 个"。</p>
     *
     * <p><b>bizType 是必传参数</b>：它决定 key 落在哪个集合上，缺了它拼出的
     * {@code likes:set:biz:type::123} 既不是任何写入路径的目标、也查不到任何数据 ——
     * 那只是把"不分类查询"的老 bug 换了个样子搬回来。所以本方法<b>没有降级分支</b>：
     * 写入路径靠 {@code LikeRecordFormDTO} 的 {@code @NotNull} 保证非空；
     * 读取路径（HTTP 与 gRPC 两个入口）在调本方法之前就会判空并返回空结果
     * （见 {@code LikedRecordServiceRedisImpl#isBizLiked} / {@code #getLikedTimes}）。</p>
     *
     * <p>本方法只做一件事：<b>如实拼 key</b>。不猜类型、不回退旧结构、不返回 null。</p>
     *
     * @param bizType 业务类型（"QA" / "NOTE"），<b>必传且非空白</b>
     * @param bizId   业务id
     * @return 完整的 Redis key
     */
    static String bizLikedKey(String bizType, Long bizId) {
        return LIKES_BIZ_TYPE_KEY_PREFIX + bizType + ":" + bizId;
    }
}
