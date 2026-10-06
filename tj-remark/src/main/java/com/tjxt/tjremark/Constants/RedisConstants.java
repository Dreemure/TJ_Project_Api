package com.tjxt.tjremark.Constants;

/**
 * 点赞业务用到的 Redis key 前缀。
 *
 * <p><b>为什么是两个 key 而不是一个</b>：点赞的写入与"点赞数通知"是**两个不同的读模型**：</p>
 * <ul>
 *   <li>{@link #LIKES_BIZ_KEY_PREFIX}：{@code Set}，存"某个业务对象被哪些用户点了赞"。
 *       判断"我有没有点过"只需 {@code SISMEMBER}，取消点赞只需 {@code SREM}，
 *       天然幂等（重复点赞不会把人数算多）—— 这是用 Set 而不是计数器自增的根本原因。</li>
 *   <li>{@link #LIKES_TIMES_KEY_PREFIX}：{@code ZSet}，按业务类型分桶存"某业务对象当前点赞数"，
 *       score 就是点赞数。定时任务用 {@code ZPOPMIN} 把**变化过的**对象批量取走
 *       （取走即删除），因此这个 ZSet 里只留"还没通知给业务方"的增量，
 *       避免每轮定时任务全量扫库。</li>
 * </ul>
 * <p>key 的具体取值保持与老项目 {@code com.tianji.remark.constants.RedisConstants} 完全一致，
 * 否则老数据（Redis 里已存在的点赞集合）在新服务上线后会读不到。</p>
 */
public interface RedisConstants {
    /** 业务对象的点赞用户集合：{@code likes:set:biz:{bizId}} → Set(userId) */
    String LIKES_BIZ_KEY_PREFIX = "likes:set:biz:";
    /** 按业务类型聚合的点赞数 ZSet：{@code likes:times:type:{bizType}} → ZSet(bizId, 点赞数) */
    String LIKES_TIMES_KEY_PREFIX = "likes:times:type:";
}
