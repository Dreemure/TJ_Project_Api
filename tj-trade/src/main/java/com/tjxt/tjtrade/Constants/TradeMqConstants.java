package com.tjxt.tjtrade.Constants;

/**
 * 交易服务 MQ 常量。
 *
 * <p><b>为什么单独放这里，而不写进 tj-common 的 {@code MqConstants.Binding}</b>：
 * 本次移植不改动其它模块（含 tj-common）。trading 侧新增的三个<b>消费者</b>绑定
 * 只被本服务使用，因此就近声明；等 tj-common 统一收录时再上移。</p>
 *
 * <p><b>硬规则（见 docs/data/mq.md 第 2 节）</b>：输入绑定名必须等于
 * {@code <@Bean 函数名>-in-0}，函数名、本接口常量、{@code spring.cloud.function.definition}
 * 与 {@code spring.cloud.stream.bindings} 四处必须同步修改，否则消息静默丢失。</p>
 */
public interface TradeMqConstants {

    /** 输入绑定名（消费者） */
    interface Binding {
        /** 支付成功：{@code pay.topic} / {@code pay.success} → {@code listenPaySuccess} */
        String PAY_SUCCESS_IN = "listenPaySuccess-in-0";
        /** 退款结果：{@code pay.topic} / {@code refund.status.change} → {@code listenRefundResult} */
        String REFUND_RESULT_IN = "listenRefundResult-in-0";
        /** 订单支付结果延迟查询：{@code trade.delay.topic} / {@code delay.order.query} → {@code listenOrderDelayQuery} */
        String ORDER_DELAY_IN = "listenOrderDelayQuery-in-0";
    }

    /**
     * outbox 事件类型（同时作为 outbox → MQ 的 routing key）。
     * <p>订单类事件统一挂在 {@code order} 聚合下，由 tj-common 的 OutboxRelay 扫描投递。
     * 事件类型 → 输出绑定名的映射配在 {@code trade-service.yaml} 的 {@code tj.outbox.routes}，
     * 新增事件类型必须同时补路由与绑定，缺路由时 OutboxRelay 会抛异常进重试/死信（不会静默丢）。</p>
     */
    interface Event {
        /** 聚合类型：订单 */
        String AGGREGATE_ORDER = "order";
        /**
         * 订单支付成功：{@code order.topic} / {@code order.pay}（tj-learning、tj-search 消费）。
         * <p>payload 为 {@code OrderBasicDTO} 的 JSON（orderId / userId / courseIds / finishTime）。</p>
         */
        String ORDER_PAY = "order.pay";
        /** 订单关闭：用户取消 / 后台关闭 */
        String ORDER_CLOSED = "trade.order.closed";
        /** 订单超时关闭：延迟查单档位耗尽 */
        String ORDER_TIMEOUT = "trade.order.timeout";
        /** 已关闭订单收到支付成功：异常补偿事件（人工/对账处理） */
        String PAY_AFTER_CLOSE = "trade.pay.after_close";
    }

    /** 消费者组（= SCSt 的 group，队列名 = destination.group），三个消费者必须各不相同 */
    interface Group {
        String TRADE_PAY_SUCCESS = "trade.pay.success";
        String TRADE_REFUND_RESULT = "trade.refund.result";
        String TRADE_DELAY_ORDER_QUERY = "trade.delay.order.query";
    }
}
