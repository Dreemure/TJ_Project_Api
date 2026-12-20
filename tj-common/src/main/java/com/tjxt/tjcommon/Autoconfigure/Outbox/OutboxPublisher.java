package com.tjxt.tjcommon.Autoconfigure.Outbox;

/**
 * Outbox 发布通道。默认通过 Spring Cloud Stream 的 {@code StreamBridge} 使用业务输出绑定。
 */
@FunctionalInterface
public interface OutboxPublisher {

    /**
     * 发布一条事件并等待消息中间件确认接收。确认结果不确定、发布被拒或消息被退回时抛出异常，
     * 由 {@link OutboxRelay} 继续处理原事件。
     *
     * @param eventId   事件 id（写入消息头 {@code outboxEventId}，供消费端幂等去重）
     * @param eventType 事件类型，用于查路由表
     * @param payload   事件 JSON（必须是消费端 DTO 的序列化结果）
     */
    void publish(long eventId, String eventType, String payload);
}
