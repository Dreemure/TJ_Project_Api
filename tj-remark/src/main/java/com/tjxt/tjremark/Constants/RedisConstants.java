package com.tjxt.tjremark.Constants;

/**
 * 点赞 Redis 键：Set 保存实际点赞关系，ZSet 仅记录待发送的计数变化。
 * <p>按 bizType 分桶，不能将通知队列当作实时计数来源。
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
     * 待通知的点赞计数队列前缀，ZSet 只是增量通知队列，不是点赞事实数据。
     */
    String LIKES_TIMES_KEY_PREFIX = "likes:times:type:";

    /**
     * 按业务类型和 ID 生成点赞集合键，避免不同类型的同号内容冲突。
     * <p>集合用于 SADD、SISMEMBER 与 SCARD 等关系及计数查询。
     *
     * @param bizType 业务类型（"QA" / "NOTE"），<b>必传且非空白</b>
     * @param bizId   业务id
     * @return 完整的 Redis key
     */
    static String bizLikedKey(String bizType, Long bizId) {
        return LIKES_BIZ_TYPE_KEY_PREFIX + bizType + ":" + bizId;
    }
}
