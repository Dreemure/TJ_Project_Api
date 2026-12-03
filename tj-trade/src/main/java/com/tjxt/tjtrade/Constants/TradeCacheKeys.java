package com.tjxt.tjtrade.Constants;

/**
 * 交易服务缓存 key 的统一拼装入入口。
 */
public final class TradeCacheKeys {

    private TradeCacheKeys() {
    }

    /**
     * 生成课程报名人数的缓存业务 Key。
     *
     * @param courseId 课程ID
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String enrollmentCount(Long courseId) {
        return "trade:enrollment-count:" + courseId;
    }

    /**
     * 生成课程购买统计的缓存业务 Key。
     *
     * @param courseId 课程ID
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String coursePurchase(Long courseId) {
        return "trade:course-purchase:" + courseId;
    }
}
