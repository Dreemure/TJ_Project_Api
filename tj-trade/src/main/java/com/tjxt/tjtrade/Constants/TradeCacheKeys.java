package com.tjxt.tjtrade.Constants;

/**
 * 交易服务缓存 key 的统一拼装入入口。
 */
public final class TradeCacheKeys {

    private TradeCacheKeys() {
    }

    public static String enrollmentCount(Long courseId) {
        return "trade:enrollment-count:" + courseId;
    }

    public static String coursePurchase(Long courseId) {
        return "trade:course-purchase:" + courseId;
    }
}
