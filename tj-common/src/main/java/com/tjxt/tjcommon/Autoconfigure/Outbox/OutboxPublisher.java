package com.tjxt.tjcommon.Autoconfigure.Outbox;

/**
 * outbox 发布通道抽象：由具备 MQ 能力的服务提供实现（默认装配基于 RabbitTemplate 的实现）。
 */
@FunctionalInterface
public interface OutboxPublisher {

    /**
     * 发送一条事件。
     *
     * @param routingKey 事件类型（routing key）
     * @param payload    事件 JSON
     */
    void publish(String routingKey, String payload);
}
