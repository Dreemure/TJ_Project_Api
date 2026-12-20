package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.messaging.Message;
import org.springframework.mock.env.MockEnvironment;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OutboxStreamPublisherTest {

    private static final String BINDING = "paySuccess-out-0";
    private static final String EVENT_TYPE = "pay.success";
    private static final String RETURNS_ENABLED = "spring.rabbitmq.publisher-returns";

    private final StreamBridge bridge = mock(StreamBridge.class);
    private final MockEnvironment environment = new MockEnvironment()
            .withProperty("tj.outbox.routes." + EVENT_TYPE, BINDING)
            .withProperty("spring.cloud.stream.bindings." + BINDING + ".destination", "pay.topic")
            .withProperty("spring.rabbitmq.publisher-confirm-type", "correlated")
            .withProperty(RETURNS_ENABLED, "true")
            .withProperty("spring.cloud.stream.rabbit.bindings." + BINDING + ".producer.use-confirm-header", "true");
    private final OutboxStreamPublisher publisher = new OutboxStreamPublisher(bridge, environment, Duration.ofMillis(100));

    @Test
    void confirmationUsesANewCorrelationIdAndTheSameEventIdOnResend() {
        List<String> attempts = new ArrayList<>();
        when(bridge.send(eq(BINDING), any(Message.class))).thenAnswer(call -> {
            Message<?> message = call.getArgument(1);
            assertEquals(42L, message.getHeaders().get(OutboxStreamPublisher.EVENT_ID_HEADER));
            assertEquals("{}", message.getPayload());
            CorrelationData correlation = correlation(message);
            attempts.add(correlation.getId());
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return true;
        });

        publisher.publish(42L, EVENT_TYPE, "{}");
        publisher.publish(42L, EVENT_TYPE, "{}");

        assertEquals(2, attempts.size());
        assertNotEquals(attempts.getFirst(), attempts.getLast());
    }

    @Test
    void returnedMessageFailsEvenWithAnAck() {
        when(bridge.send(eq(BINDING), any(Message.class))).thenAnswer(call -> {
            CorrelationData correlation = correlation(call.getArgument(1));
            correlation.setReturned(new ReturnedMessage(new org.springframework.amqp.core.Message(new byte[0]),
                    312, "NO_ROUTE", "pay.topic", EVENT_TYPE));
            correlation.getFuture().complete(new CorrelationData.Confirm(true, null));
            return true;
        });

        var failure = assertThrows(IllegalStateException.class, () -> publisher.publish(42L, EVENT_TYPE, "{}"));
        assertTrue(failure.getMessage().contains("NO_ROUTE"));
    }

    @Test
    void negativeConfirmationFails() {
        when(bridge.send(eq(BINDING), any(Message.class))).thenAnswer(call -> {
            correlation(call.getArgument(1)).getFuture().complete(new CorrelationData.Confirm(false, "queue failure"));
            return true;
        });

        var failure = assertThrows(IllegalStateException.class, () -> publisher.publish(42L, EVENT_TYPE, "{}"));
        assertTrue(failure.getMessage().contains("NACK"));
    }

    @Test
    void acceptedSendWithoutBrokerConfirmationFailsOnTimeout() {
        when(bridge.send(eq(BINDING), any(Message.class))).thenReturn(true);

        var failure = assertThrows(IllegalStateException.class, () -> publisher.publish(42L, EVENT_TYPE, "{}"));
        assertTrue(failure.getMessage().contains("超时"));
    }

    @Test
    void disabledReturnsPreventsPublishBeforeAnUnroutableAckCanBeAccepted() {
        environment.setProperty(RETURNS_ENABLED, "false");

        assertThrows(IllegalStateException.class, () -> publisher.publish(42L, EVENT_TYPE, "{}"));
        verifyNoInteractions(bridge);
    }

    private CorrelationData correlation(Message<?> message) {
        return message.getHeaders().get(AmqpHeaders.PUBLISH_CONFIRM_CORRELATION, CorrelationData.class);
    }
}
