package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.core.env.Environment;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

/**
 * 基于 Spring Cloud Stream 的 outbox 发布器。
 * <p>按 {@code tj.outbox.routes.<eventType>=<输出绑定名>} 找到业务已有的输出绑定，
 * 用该绑定把 outbox 里的 JSON 原样投出去；事件 id 放进 {@code outboxEventId} 头。</p>
 * <p>找不到路由时直接抛异常，让 relay 走重试 / 死信，而不是假装发布成功。</p>
 */
public class OutboxStreamPublisher implements OutboxPublisher {

    /** 消费端可用于幂等去重的事件 id 头。 */
    public static final String EVENT_ID_HEADER = "outboxEventId";

    private final StreamBridge streamBridge;
    private final Environment environment;

    public OutboxStreamPublisher(StreamBridge streamBridge, Environment environment) {
        this.streamBridge = streamBridge;
        this.environment = environment;
    }

    @Override
    public void publish(long eventId, String eventType, String payload) {
        String binding = environment.getProperty("tj.outbox.routes." + eventType);
        if (binding == null || binding.isBlank()) {
            throw new IllegalStateException("outbox 未配置路由：tj.outbox.routes." + eventType);
        }
        Message<String> message = MessageBuilder.withPayload(payload)
                .setHeader("contentType", "application/json")
                .setHeader(EVENT_ID_HEADER, eventId)
                .build();
        boolean sent = streamBridge.send(binding, message);
        if (!sent) {
            throw new IllegalStateException("outbox 发送被 StreamBridge 拒绝：" + eventType + " -> " + binding);
        }
    }
}
