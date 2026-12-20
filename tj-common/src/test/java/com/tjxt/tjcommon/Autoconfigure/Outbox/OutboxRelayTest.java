package com.tjxt.tjcommon.Autoconfigure.Outbox;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxRelayTest {

    private static final String LOCK_KEY = "outbox:relay:lock:pay-service";
    private static final Duration ROUND_BUDGET = Duration.ofSeconds(20);
    /** 固定时钟，退避时间可精确断言。 */
    private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 1, 0, 0, 0);

    @Mock
    private OutboxEventMapper outboxEventMapper;

    @Mock
    private OutboxPublisher outboxPublisher;

    @Mock
    private ObjectProvider<OutboxPublisher> publisherProvider;

    @Mock
    private ObjectProvider<StringRedisTemplate> redisProvider;

    private Logger relayLogger;
    private ListAppender<ILoggingEvent> appender;

    @BeforeEach
    void attachLogCapture() {
        relayLogger = (Logger) LoggerFactory.getLogger(OutboxRelay.class);
        appender = new ListAppender<>();
        appender.start();
        relayLogger.addAppender(appender);
    }

    @AfterEach
    void detachLogCapture() {
        relayLogger.detachAppender(appender);
    }

    private OutboxRelay relay() {
        return relay(null);
    }

    private OutboxRelay relay(ObjectProvider<MeterRegistry> meterProvider) {
        return relay(meterProvider, System::nanoTime);
    }

    private OutboxRelay relay(ObjectProvider<MeterRegistry> meterProvider, LongSupplier nanoTime) {
        return new OutboxRelay(outboxEventMapper, publisherProvider, redisProvider,
                meterProvider, "pay-service", ROUND_BUDGET, FIXED_CLOCK, nanoTime);
    }

    @SuppressWarnings("unchecked")
    private ObjectProvider<MeterRegistry> meterProvider(SimpleMeterRegistry registry) {
        ObjectProvider<MeterRegistry> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(registry);
        return provider;
    }

    private OutboxEvent event(long id, int attempts) {
        return event(id, "pay.success", "{}", attempts);
    }

    private OutboxEvent event(long id, String type, String payload, int attempts) {
        OutboxEvent event = new OutboxEvent();
        event.setId(id);
        event.setEventType(type);
        event.setPayload(payload);
        event.setStatus(0);
        event.setAttempts(attempts);
        return event;
    }

    private boolean hasError(String text) {
        return appender.list.stream()
                .anyMatch(e -> e.getLevel() == Level.ERROR && e.getFormattedMessage().contains(text));
    }

    @Test
    void skipsWhenAnotherInstanceHoldsLock() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        var redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        var ops = (org.springframework.data.redis.core.ValueOperations<String, String>)
                mock(org.springframework.data.redis.core.ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(eq(LOCK_KEY), any(String.class), eq(OutboxRelay.LOCK_TTL))).thenReturn(false);
        when(redisProvider.getIfAvailable()).thenReturn(redis);

        relay().relay();

        verify(outboxEventMapper, never()).selectPending(100);
        verify(outboxEventMapper, never()).countDue();
        verify(outboxEventMapper, never()).countPendingRetry();
    }

    @Test
    void publishesPendingEventsAndMarksThem() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(
                event(1L, "pay.success", "{\"orderId\":1}", 0),
                event(2L, "trade.order.closed", "{\"orderId\":2}", 0)));

        relay().relay();

        verify(outboxPublisher).publish(1L, "pay.success", "{\"orderId\":1}");
        verify(outboxPublisher).publish(2L, "trade.order.closed", "{\"orderId\":2}");
        verify(outboxEventMapper).markPublished(1L);
        verify(outboxEventMapper).markPublished(2L);
        assertFalse(hasError("outbox"));
    }

    @Test
    void markFailedWhenPublishThrows() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(event(1L, 0)));
        doThrow(new IllegalStateException("mq down")).when(outboxPublisher).publish(anyLong(), eq("pay.success"), eq("{}"));

        relay().relay();

        // 第 1 次失败：attempts 由 SQL +1，下次投递时间 = now + 10s
        verify(outboxEventMapper).markFailed(1L, NOW.plusSeconds(10));
        verify(outboxEventMapper, never()).markPublished(anyLong());
        verify(outboxEventMapper, never()).insertDeadLetter(anyLong(), any());
        verify(outboxEventMapper, never()).markDead(anyLong());
    }

    @Test
    void republishesConfirmedEventAfterDatabaseWriteFails() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(event(1L, 0)));
        when(outboxEventMapper.markPublished(1L)).thenThrow(new IllegalStateException("db down")).thenReturn(1);
        OutboxRelay relay = relay();

        relay.relay();
        relay.relay();

        verify(outboxPublisher, times(2)).publish(1L, "pay.success", "{}");
        verify(outboxEventMapper, times(2)).markPublished(1L);
        verify(outboxEventMapper, never()).markFailed(anyLong(), any());
    }

    @Test
    void leavesUnsentEventsPendingWhenRoundBudgetRunsOut() {
        AtomicLong elapsedNanos = new AtomicLong();
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(event(1L, 0), event(2L, 0)));
        doAnswer(call -> {
            elapsedNanos.set(ROUND_BUDGET.toNanos());
            return null;
        }).when(outboxPublisher).publish(1L, "pay.success", "{}");

        relay(null, elapsedNanos::get).relay();

        verify(outboxEventMapper).markPublished(1L);
        verify(outboxPublisher, never()).publish(2L, "pay.success", "{}");
        verify(outboxEventMapper, never()).markPublished(2L);
        verify(outboxEventMapper, never()).markFailed(anyLong(), any());
    }

    @ParameterizedTest(name = "已失败 {0} 次 → 下次退避 {1}s")
    @CsvSource({"0,10", "1,60", "2,300", "3,1800", "4,1800"})
    void schedulesNextAttemptWithExponentialBackoff(int currentAttempts, long expectedDelaySeconds) {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(event(5L, currentAttempts)));
        doThrow(new IllegalStateException("mq down")).when(outboxPublisher).publish(anyLong(), eq("pay.success"), eq("{}"));

        relay().relay();

        verify(outboxEventMapper).markFailed(5L, NOW.plusSeconds(expectedDelaySeconds));
        verify(outboxEventMapper, never()).insertDeadLetter(anyLong(), any());
    }

    @Test
    void movesEventToDeadLetterWhenAttemptsReachLimit() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        // 已有 5 次失败，本次是第 6 次 → 转死信
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(event(7L, 5)));
        doThrow(new IllegalStateException("mq down")).when(outboxPublisher).publish(anyLong(), eq("pay.success"), eq("{}"));

        relay().relay();

        verify(outboxEventMapper).insertDeadLetter(7L, "mq down");
        verify(outboxEventMapper).markDead(7L);
        verify(outboxEventMapper, never()).markFailed(anyLong(), any());
        assertTrue(hasError("死信"), "转入死信必须打 error 日志");
    }

    @Test
    void logsErrorWhenDueBacklogExceedsThreshold() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.countDue()).thenReturn(501L);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of());

        relay().relay();

        assertTrue(hasError("outbox 积压"), "积压超过 500 必须打 error 日志");
    }

    @Test
    void doesNotAlertWhenBacklogAtThreshold() {
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.countDue()).thenReturn(500L);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of());

        relay().relay();

        assertFalse(hasError("outbox 积压"));
    }

    @Test
    void recordsMetersWhenMicrometerPresent() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.countDue()).thenReturn(12L);
        when(outboxEventMapper.countPendingRetry()).thenReturn(3L);
        OutboxEvent retrying = event(9L, 5);
        retrying.setCreatedAt(NOW.minusSeconds(42));
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(retrying));
        doThrow(new IllegalStateException("mq down")).when(outboxPublisher).publish(anyLong(), eq("pay.success"), eq("{}"));

        relay(meterProvider(registry)).relay();

        assertEquals(12.0d, registry.get("outbox.pending.due").gauge().value(), 0.001d);
        assertEquals(3.0d, registry.get("outbox.pending.retry").gauge().value(), 0.001d);
        assertEquals(1.0d, registry.get("outbox.deadletter").counter().count(), 0.001d);
        Timer failureTimer = registry.get("outbox.publish.latency").tag("outcome", "failure").timer();
        assertEquals(1L, failureTimer.count());
        assertEquals(42.0d, failureTimer.totalTime(TimeUnit.SECONDS), 0.001d);
        assertNull(registry.find("outbox.publish.latency").tag("outcome", "success").timer(),
                "发布失败时不应记 success 耗时");
    }

    @Test
    void recordsPublishLatencyOnSuccess() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        OutboxEvent published = event(11L, 0);
        published.setCreatedAt(NOW.minusSeconds(7));
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of(published));

        relay(meterProvider(registry)).relay();

        Timer successTimer = registry.get("outbox.publish.latency").tag("outcome", "success").timer();
        assertEquals(1L, successTimer.count());
        assertEquals(7.0d, successTimer.totalTime(TimeUnit.SECONDS), 0.001d);
        verify(outboxEventMapper).markPublished(11L);
        assertNull(registry.find("outbox.publish.latency").tag("outcome", "failure").timer(),
                "发布成功时不应记 failure 耗时");
    }

    @Test
    void refreshesPendingRetryGaugeEveryRound() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of());
        when(outboxEventMapper.countPendingRetry()).thenReturn(2L, 7L);

        OutboxRelay relay = relay(meterProvider(registry));
        relay.relay();
        assertEquals(2.0d, registry.get("outbox.pending.retry").gauge().value(), 0.001d);
        relay.relay();
        assertEquals(7.0d, registry.get("outbox.pending.retry").gauge().value(), 0.001d);
    }

    @Test
    void recordsLockFailureWhenAnotherInstanceHoldsLock() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        var redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        var ops = (ValueOperations<String, String>) mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(eq(LOCK_KEY), any(String.class), eq(OutboxRelay.LOCK_TTL))).thenReturn(false);
        when(redisProvider.getIfAvailable()).thenReturn(redis);

        relay(meterProvider(registry)).relay();

        assertEquals(1.0d, registry.get("outbox.lock.failures").counter().count(), 0.001d);
        assertNull(registry.find("outbox.lock.lost").counter(), "没拿到锁不应记锁丢失");
        verify(outboxEventMapper, never()).selectPending(100);
        verify(outboxEventMapper, never()).countPendingRetry();
    }

    @Test
    void recordsLockLostWhenTokenChangedBeforeRelease() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        when(publisherProvider.getIfAvailable()).thenReturn(outboxPublisher);
        var redis = mock(StringRedisTemplate.class);
        @SuppressWarnings("unchecked")
        var ops = (ValueOperations<String, String>) mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(ops);
        when(ops.setIfAbsent(eq(LOCK_KEY), any(String.class), eq(OutboxRelay.LOCK_TTL))).thenReturn(true);
        when(redis.execute(org.mockito.ArgumentMatchers.<RedisScript<Long>>any(), eq(List.of(LOCK_KEY)), anyString()))
                .thenReturn(0L);
        when(outboxEventMapper.selectPending(100)).thenReturn(List.of());
        when(redisProvider.getIfAvailable()).thenReturn(redis);

        relay(meterProvider(registry)).relay();

        assertEquals(1.0d, registry.get("outbox.lock.lost").counter().count(), 0.001d);
        assertNull(registry.find("outbox.lock.failures").counter(), "拿到锁不应记抢锁失败");
        verify(redis, never()).delete(anyString());
    }

    @Test
    void doesNothingWithoutPublisher() {
        when(publisherProvider.getIfAvailable()).thenReturn(null);

        relay().relay();

        verify(outboxEventMapper, never()).selectPending(anyInt());
        verify(outboxEventMapper, never()).countDue();
        verify(outboxEventMapper, never()).countPendingRetry();
    }
}
