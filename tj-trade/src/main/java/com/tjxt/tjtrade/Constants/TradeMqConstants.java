package com.tjxt.tjtrade.Constants;

/**
 * 交易服务使用的输入绑定、消费组和 Outbox 事件类型。
 *
 * <p>输入绑定名为 {@code <消费者函数名>-in-0}。改名时需要同步更新消费者、绑定常量、
 * {@code spring.cloud.function.definition} 和 {@code spring.cloud.stream.bindings}。</p>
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
     * 订单类 Outbox 事件，由 Relay 扫描后发送。
     * <p>{@code trade-service.yaml} 里的 {@code tj.outbox.routes} 把事件类型映射到输出绑定。
     * 新增事件时同时配置绑定、routing key 和接收方。</p>
     */
    interface Event {
        /** 聚合类型：订单 */
        String AGGREGATE_ORDER = "order";
        /**
         * 订单支付成功：{@code order.topic} / {@code order.pay}（tj-learning、tj-search 消费）。
         * <p>payload 为 {@code OrderBasicDTO} 的 JSON（orderId / userId / courseIds / finishTime）。</p>
         */
        String ORDER_PAY = "order.pay";
        /** 订单关闭后收到支付成功结果，供值班人员核对支付和退款状态。 */
        String PAY_AFTER_CLOSE = "trade.pay.after_close";
    }

    /** 消费者组（= SCSt 的 group，队列名 = destination.group），三个消费者必须各不相同 */
    interface Group {
        String TRADE_PAY_SUCCESS = "trade.pay.success";
        String TRADE_REFUND_RESULT = "trade.refund.result";
        String TRADE_DELAY_ORDER_QUERY = "trade.delay.order.query";
    }
}
