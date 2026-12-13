package com.tjxt.tjpromotion.Constants;

/**
 * 优惠促销服务的常量（Redis key、Lua 脚本返回值对应的错误文案、规则串格式）。
 */
public interface PromotionConstants {

    /** 发放中优惠券列表的读缓存。 */
    String ISSUING_COUPON_LIST_KEY = "promotion:issuing-coupon-list";

    /** 兑换码序列号的自增 key（Redis String，INCRBY 发放数量） */
    String COUPON_CODE_SERIAL_KEY = "coupon:code:serial";

    /** 兑换码是否已使用的位图 key（Redis Bitmap，offset = 序列号） */
    String COUPON_CODE_MAP_KEY = "coupon:code:map";

    /** 优惠券信息缓存 key 前缀（Redis Hash：issueBeginTime/issueEndTime/totalNum/userLimit） */
    String COUPON_CACHE_KEY_PREFIX = "prs:coupon:";

    /** 用户领券次数缓存 key 前缀（Redis Hash：field=userId，value=已领数量） */
    String USER_COUPON_CACHE_KEY_PREFIX = "prs:user:coupon:";

    /** 兑换码序列号区间 key（Redis ZSet：member=couponId，score=该券兑换码的最大序列号） */
    String COUPON_RANGE_KEY = "coupon:code:range";

    /* ==================== outbox 事件（写入见 tj-common 的 OutboxWriter） ==================== */

    /**
     * outbox 聚合类型：优惠券。
     * <p>当前只有一个事件 {@link #OUTBOX_EVENT_COUPON_RECEIVE}，aggregateId 用「用户 id:券模板 id」
     * 的业务主键（用户券在消费端才 INSERT，写事件时还拿不到 {@code user_coupon.id}）。</p>
     */
    String OUTBOX_AGGREGATE_COUPON = "coupon";

    /**
     * outbox 事件类型：领券请求（手动领取 / 兑换码兑换共用）。
     * <p>值必须与路由 key 的后半段一致：{@code tj.outbox.routes.coupon.receive}，见
     * {@code docker/nacos/promotion-service.yaml}；payload 是消费端 {@code Consumer<UserCouponDTO>}
     * 直接反序列化的 DTO JSON。原有的 {@code promotion.coupon.issued} / {@code promotion.coupon.used}
     * 两个事件没有消费者也没有路由，已随本次改造删除。</p>
     */
    String OUTBOX_EVENT_COUPON_RECEIVE = "coupon.receive";

    /** 领券 Lua 脚本返回值（1~4）对应的提示，顺序必须与 {@code lua/receive_coupon.lua} 一致 */
    String[] RECEIVE_COUPON_ERROR_MSG = {
            "活动未开始",
            "库存不足",
            "活动已经结束",
            "领取次数过多",
    };

    /** 兑换码 Lua 脚本返回值（1~5）对应的提示，顺序必须与 {@code lua/exchange_coupon.lua} 一致 */
    String[] EXCHANGE_COUPON_ERROR_MSG = {
            "兑换码已兑换",
            "无效兑换码",
            "活动未开始",
            "活动已经结束",
            "领取次数过多",
    };

    /**
     * 规则串的两种可接受写法（解析实现见 {@code Utils/DiscountRuleCodec}）：
     * <ol>
     *   <li>老项目的规则描述，如 {@code 满100.00减10.00}、{@code 每满100减10，上限30}、
     *       {@code 满100打8折，上限50元}、{@code 无门槛抵5元}；</li>
     *   <li>结构化写法 {@code 4:10000:1000:0}（折扣类型:门槛:折扣值:上限，单位分），无精度损失。</li>
     * </ol>
     */
    String RULE_DOC = "规则串：展示文案 或 类型:门槛:折扣值:上限";
}
