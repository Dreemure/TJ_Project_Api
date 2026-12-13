package com.tjxt.payservice.Constants;

/**
 * 支付服务的 outbox 事件常量。
 *
 * <p><b>为什么单独放这里，而不写进 tj-common 的 {@code MqConstants}</b>：本次改造只动 pay-service，
 * 不改 tj-common。事件类型只在支付服务内使用，因此就近声明；等 tj-common 统一收录时再上移。</p>
 *
 * <p><b>硬规则</b>：outbox 事件类型同时作为投递路由键，事件类型 → 输出绑定名的映射配在
 * {@code docker/nacos/pay-service.yaml} 的 {@code tj.outbox.routes}。新增事件类型必须同时补
 * 路由与绑定，否则 {@code OutboxPublisher} 会抛异常，由 OutboxRelay 重试 / 进死信（不会静默丢）。</p>
 */
public interface PayMqConstants {

    /** outbox 事件类型（同时是 pay.topic 上的 routing key） */
    interface Event {

        /** 聚合类型：支付。支付单、退款单的事件都挂在 payment 聚合下，聚合 id 用各自主键 */
        String AGGREGATE_PAYMENT = "payment";

        /**
         * 支付成功：{@code pay.topic} / {@code pay.success} → {@code paySuccess-out-0}（tj-trade 消费）。
         * <p>payload 为 {@code PayResultDTO} 的 JSON。</p>
         */
        String PAY_SUCCESS = "pay.success";

        /**
         * 退款状态变更：{@code pay.topic} / {@code refund.status.change} → {@code refundChange-out-0}
         * （tj-trade 消费）。
         * <p>payload 为 {@code RefundResultDTO} 的 JSON。事件类型沿用老代码的 {@code pay.refund.success}
         * 字面量（历史契约），状态由 DTO 的 status 字段区分成功 / 失败 / 退款中。</p>
         */
        String REFUND_RESULT = "pay.refund.success";
    }
}
