package com.tjxt.tjtrade.Enums;

import lombok.Getter;

/**
 * 订单取消原因，写入 {@code order.message}。
 * <p>移植自老项目 {@code com.tianji.trade.constants.OrderCancelReason}。</p>
 */
@Getter
public enum OrderCancelReason {
    USER_CANCEL("用户取消订单"),
    TIME_OUT("订单超时取消"),
    ;

    private final String msg;

    OrderCancelReason(String msg) {
        this.msg = msg;
    }
}
