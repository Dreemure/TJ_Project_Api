package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxRelayTest {

    @Mock
    private OutboxEventMapper outboxEventMapper;

    @Mock
    private OutboxPublisher outboxPublisher;

    @Mock
    private ObjectProvider<OutboxPublisher> publisherProvider;

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    private OutboxRelay relay() {
        return new OutboxRelay(outboxEventMapper, publisherProvider, redisProvider, 100, Duration.ofSeconds(30));
    }

    private OutboxEvent event(long id, String type, String payload) {
        OutboxEvent event = new OutboxEvent();
        event.setId(id);
        event.setEventType(type);
        event.setPayload(payload);
        event.setStatus(0);
        return event;
    }

    @Test
    void skipsWhenAnotherInstanceHoldsLock() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        var redis = org.mockito.Mockito.mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        var ops = (org.springframework.data.redis.core.ValueOperations<String, String>)
                org.mockito.Mockito.mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(org.mockito.ArgumentMatchers.eq("outbox:relay:lock"),
                org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.any(java.time.Duration.class))).thenReturn(false);
        when(redisProvider.getIfAvailable()).thenReturn(redis);

        relay().relay();

        verify(outboxEventMapper, never()).selectPending(100);
    }

    @Test
    void publishesPendingEventsAndMarksThem() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(
                event(1L, "trade.order.closed", "{\"orderId\":1}"),
                event(2L, "trade.order.timeout", "{\"orderId\":2}")));

        relay().relay();

        verify(outboxPublisher).publish("trade.order.closed", "{\"orderId\":1}");
        verify(outboxPublisher).publish("trade.order.timeout", "{\"orderId\":2}");
        verify(outboxEventMapper).markPublished(1L);
        verify(outboxEventMapper).markPublished(2L);
    }

    @Test
    void markFailedWhenPublishThrows() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(event(1L, "pay.success", "{}")));
        doThrow(new IllegalStateException("mq down")).when(outboxPublisher).publish("pay.success", "{}");

        relay().relay();

        verify(outboxEventMapper).markFailed(1L);
    }

    @Test
    void doesNothingWithoutPublisher() {
        when(publisherProvider.getIfAvailable()).thenReturn(null);

        relay().relay();

        verify(outboxEventMapper, never()).selectPending(anyInt());
    }
}
