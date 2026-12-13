package com.tjxt.tjcommon.Autoconfigure.Outbox;

/**
 * outbox 发布通道抽象：由具备 MQ 能力的服务提供实现。
 * <p>v2 起默认实现改为走 Spring Cloud Stream 的 {@code StreamBridge}，
 * 用事件类型到输出绑定名的映射（{@code tj.outbox.routes.<eventType>}）投递，
 * 这样 outbox 与业务直发明细同一套交换机 / routing key / 消息格式，消费端无需改。</p>
 */
@FunctionalInterface
public interface OutboxPublisher {

    /**
     * 发送一条事件。
     *
     * @param eventId   事件 id（写入消息头 {@code outboxEventId}，供消费端幂等去重）
     * @param eventType 事件类型，用于查路由表
     * @param payload   事件 JSON（必须是消费端 DTO 的序列化结果）
     */
    void publish(long eventId, String eventType, String payload);
}
