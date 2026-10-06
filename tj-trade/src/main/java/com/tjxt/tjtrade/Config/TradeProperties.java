package com.tjxt.tjtrade.Config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 交易服务业务参数。
 * <p>移植自老项目 {@code com.tianji.trade.config.TradeProperties}，前缀保持 {@code tj.trade}，
 * 因此老项目的 {@code tj.trade.max-course-amount} / {@code tj.trade.pay-order-ttl-minutes}
 * 配置项可以直接沿用（当前 trade-service.yaml 未显式配置，走下面两个默认值）。</p>
 */
@Data
@Component
@ConfigurationProperties(prefix = "tj.trade")
public class TradeProperties {

    /** 单次允许购买的最大课程数量（同时是购物车容量上限） */
    private int maxCourseAmount = 10;

    /** 订单支付的最大等待时间，单位分钟 */
    private int payOrderTTLMinutes = 30;
}
