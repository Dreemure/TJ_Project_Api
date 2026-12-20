package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.core.env.Environment;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * 通过 Spring Cloud Stream 发布 Outbox 事件并等待 RabbitMQ 确认。
 * <p>每次发送使用新的 {@link CorrelationData}，把 RabbitMQ 对本次发送的确认和退回结果交给正确的调用。
 * 同一事件重发时，消息头 {@code outboxEventId} 保持不变，供消费者去重。</p>
 */
public class OutboxStreamPublisher implements OutboxPublisher {

    /** 消费端可用于幂等去重的事件 id 头。 */
    public static final String EVENT_ID_HEADER = "outboxEventId";

    private final StreamBridge streamBridge;
    private final Environment environment;
    private final long confirmTimeoutMillis;

    public OutboxStreamPublisher(StreamBridge streamBridge, Environment environment, Duration confirmTimeout) {
        if (confirmTimeout.toMillis() <= 0) {
            throw new IllegalArgumentException("Outbox 发布确认超时必须至少为 1 毫秒");
        }
        this.streamBridge = streamBridge;
        this.environment = environment;
        this.confirmTimeoutMillis = confirmTimeout.toMillis();
    }

    @Override
    public void publish(long eventId, String eventType, String payload) {
        String binding = environment.getProperty("tj.outbox.routes." + eventType);
        if (binding == null || binding.isBlank()) {
            throw new IllegalStateException("outbox 未配置路由：tj.outbox.routes." + eventType);
        }
        requireConfirmedBinding(binding);

        // RabbitMQ 的确认对应本次发送，业务去重对应原 outbox 事件。这两个编号的有效范围不同。
        CorrelationData correlation = new CorrelationData(UUID.randomUUID().toString());
        Message<String> message = MessageBuilder.withPayload(payload)
                .setHeader("contentType", "application/json")
                .setHeader(EVENT_ID_HEADER, eventId)
                .setHeader(AmqpHeaders.PUBLISH_CONFIRM_CORRELATION, correlation)
                .build();
        if (!streamBridge.send(binding, message)) {
            throw new IllegalStateException("outbox 发送被 StreamBridge 拒绝：" + eventType + " -> " + binding);
        }
        awaitConfirmation(correlation, binding);
    }

    /** 检查显式路由和确认配置，避免 StreamBridge 动态创建错误交换机或只收到无路由的 ACK。 */
    private void requireConfirmedBinding(String binding) {
        String destination = environment.getProperty("spring.cloud.stream.bindings." + binding + ".destination");
        if (destination == null || destination.isBlank()) {
            throw new IllegalStateException("outbox 输出绑定未配置目标交换机：" + binding);
        }
        boolean confirmsEnabled = "correlated".equalsIgnoreCase(
                environment.getProperty("spring.rabbitmq.publisher-confirm-type"));
        boolean returnsEnabled = environment.getProperty("spring.rabbitmq.publisher-returns", Boolean.class, false);
        boolean confirmHeaderEnabled = environment.getProperty(
                "spring.cloud.stream.rabbit.bindings." + binding + ".producer.use-confirm-header", Boolean.class, false);
        if (!confirmsEnabled || !returnsEnabled || !confirmHeaderEnabled) {
            throw new IllegalStateException("outbox 输出绑定必须启用 RabbitMQ 关联确认、消息退回和确认头：" + binding);
        }
    }

    /** RabbitMQ 可能确认不可路由的消息，收到 ACK 后还要检查 Spring AMQP 记录的退回结果。 */
    private void awaitConfirmation(CorrelationData correlation, String binding) {
        CorrelationData.Confirm confirm;
        try {
            confirm = correlation.getFuture().get(confirmTimeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new IllegalStateException("outbox 等待 RabbitMQ 发布确认超时：" + binding, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("outbox 等待 RabbitMQ 发布确认被中断：" + binding, e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("outbox 获取 RabbitMQ 发布确认失败：" + binding, e.getCause());
        }

        var returned = correlation.getReturned();
        if (returned != null) {
            throw new IllegalStateException("outbox 消息被 RabbitMQ 退回：" + returned.getReplyText()
                    + "，交换机=" + returned.getExchange() + "，路由键=" + returned.getRoutingKey());
        }
        if (!confirm.ack()) {
            throw new IllegalStateException("outbox 发布收到 RabbitMQ NACK：" + binding + "，原因=" + confirm.reason());
        }
    }
}
