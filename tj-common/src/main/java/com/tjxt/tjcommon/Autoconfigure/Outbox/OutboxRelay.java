package com.tjxt.tjcommon.Autoconfigure.Outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * outbox 发布端：定时扫描待发布事件，交给 {@link OutboxPublisher} 发送后标记已发布。
 * <p>发送失败按指数退避重试（10s → 1m → 5m → 30m），第 {@value #MAX_ATTEMPTS} 次失败转入
 * outbox_dead_letter 并在原表标记 status = 2；业务事务已提交，不会丢事件。</p>
 * <p>每轮统计已到期的积压条数，超过 {@value #BACKLOG_ALERT_THRESHOLD} 打 error 日志（有 micrometer 时同时记 meter）。</p>
 * <p>多副本部署时用 Redis 抢占式锁保证同一时刻只有一个实例在发布，避免重复投递；
 * 没有 Redis 的服务退化为本地单实例模式。</p>
 */
@Slf4j
public class OutboxRelay {

    private static final String LOCK_KEY = "outbox:relay:lock";

    /** 重试上限：第 6 次失败即转死信。 */
    static final int MAX_ATTEMPTS = 6;

    /** 退避阶梯 = 第 1~5 次失败后的等待时间，第 6 次直接进死信。 */
    static final Duration[] RETRY_BACKOFF = {
            Duration.ofSeconds(10),
            Duration.ofMinutes(1),
            Duration.ofMinutes(5),
            Duration.ofMinutes(30),
            Duration.ofMinutes(30)
    };

    /** 已到期且未发布的积压告警阈值。 */
    static final long BACKLOG_ALERT_THRESHOLD = 500;

    /** 死信 reason 上限，与 outbox_dead_letter.reason 列宽一致。 */
    private static final int REASON_MAX_LENGTH = 500;

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectProvider<OutboxPublisher> publisherProvider;
    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final ObjectProvider<MeterRegistry> meterRegistryProvider;
    private final int batchSize;
    private final Duration lockTtl;
    private final Clock clock;

    /** 最近一轮统计到的到期待发布条数，仅用于 micrometer gauge。 */
    private final AtomicLong dueBacklog = new AtomicLong();
    private volatile boolean backlogGaugeRegistered;
    private volatile Counter deadLetterCounter;

    public OutboxRelay(OutboxEventMapper outboxEventMapper,
                       ObjectProvider<OutboxPublisher> publisherProvider,
                       ObjectProvider<StringRedisTemplate> redisProvider,
                       int batchSize,
                       Duration lockTtl) {
        this(outboxEventMapper, publisherProvider, redisProvider, null, batchSize, lockTtl, Clock.systemDefaultZone());
    }

    public OutboxRelay(OutboxEventMapper outboxEventMapper,
                       ObjectProvider<OutboxPublisher> publisherProvider,
                       ObjectProvider<StringRedisTemplate> redisProvider,
                       ObjectProvider<MeterRegistry> meterRegistryProvider,
                       int batchSize,
                       Duration lockTtl,
                       Clock clock) {
        this.outboxEventMapper = outboxEventMapper;
        this.publisherProvider = publisherProvider;
        this.redisProvider = redisProvider;
        this.meterRegistryProvider = meterRegistryProvider;
        this.batchSize = batchSize;
        this.lockTtl = lockTtl;
        this.clock = clock == null ? Clock.systemDefaultZone() : clock;
    }

    @Scheduled(fixedDelayString = "${tj.outbox.relay-interval-ms:5000}")
    public void relay() {
        OutboxPublisher publisher = publisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        String lockToken = redis == null ? null : UUID.randomUUID().toString();
        if (redis != null) {
            Boolean acquired = redis.opsForValue().setIfAbsent(LOCK_KEY, lockToken, lockTtl);
            if (!Boolean.TRUE.equals(acquired)) {
                return;
            }
        }
        try {
            relayPending(publisher);
        } finally {
            releaseLock(redis, lockToken);
        }
    }

    private void relayPending(OutboxPublisher publisher) {
        reportBacklog(countDue());

        List<OutboxEvent> pending = outboxEventMapper.selectPending(batchSize);
        for (OutboxEvent event : pending) {
            try {
                publisher.publish(event.getId(), event.getEventType(), event.getPayload());
                outboxEventMapper.markPublished(event.getId());
            } catch (Exception e) {
                handleFailure(event, e);
            }
        }
        if (!pending.isEmpty()) {
            log.debug("outbox relay 本轮发布 {} 条", pending.size());
        }
    }

    /** 失败处理：未达上限按退避安排下次投递，达到上限转入死信表。 */
    private void handleFailure(OutboxEvent event, Exception cause) {
        int attempts = (event.getAttempts() == null ? 0 : event.getAttempts()) + 1;
        String reason = truncateReason(cause.getMessage());
        if (attempts >= MAX_ATTEMPTS) {
            outboxEventMapper.insertDeadLetter(event.getId(), reason);
            outboxEventMapper.markDead(event.getId());
            recordDeadLetter();
            log.error("outbox 事件进入死信 id={} type={} attempts={}：{}",
                    event.getId(), event.getEventType(), attempts, reason);
            return;
        }
        Duration delay = backoff(attempts);
        LocalDateTime nextAttemptAt = LocalDateTime.now(clock).plus(delay);
        outboxEventMapper.markFailed(event.getId(), nextAttemptAt);
        log.warn("outbox 发布失败 id={} type={} 第 {} 次，{} 后重试：{}",
                event.getId(), event.getEventType(), attempts, delay, cause.getMessage());
    }

    /** 第 {@code attempts} 次失败后的等待时间；超出阶梯按最后一档封顶。 */
    static Duration backoff(int attempts) {
        int index = Math.min(Math.max(attempts, 1), RETRY_BACKOFF.length) - 1;
        return RETRY_BACKOFF[index];
    }

    private static String truncateReason(String message) {
        if (message == null || message.isBlank()) {
            return "unknown";
        }
        return message.length() <= REASON_MAX_LENGTH ? message : message.substring(0, REASON_MAX_LENGTH);
    }

    /** 统计失败不影响发布主流程，按 0 处理。 */
    private long countDue() {
        try {
            return outboxEventMapper.countDue();
        } catch (Exception e) {
            log.debug("outbox 积压统计失败：{}", e.getMessage());
            return 0L;
        }
    }

    private void reportBacklog(long due) {
        recordBacklogGauge(due);
        if (due <= BACKLOG_ALERT_THRESHOLD) {
            return;
        }
        log.error("outbox 积压：status=0 且已到期 {} 条，超过阈值 {}，发布端可能故障或 MQ 不可用",
                due, BACKLOG_ALERT_THRESHOLD);
    }

    private void recordBacklogGauge(long due) {
        MeterRegistry registry = meterRegistry();
        if (registry == null) {
            return;
        }
        try {
            dueBacklog.set(due);
            if (!backlogGaugeRegistered) {
                Gauge.builder("outbox.pending.due", dueBacklog, AtomicLong::get)
                        .description("outbox 已到期待发布事件数")
                        .register(registry);
                backlogGaugeRegistered = true;
            }
        } catch (Exception e) {
            log.debug("记录 outbox 积压 meter 失败：{}", e.getMessage());
        }
    }

    private void recordDeadLetter() {
        MeterRegistry registry = meterRegistry();
        if (registry == null) {
            return;
        }
        try {
            Counter counter = deadLetterCounter;
            if (counter == null) {
                counter = Counter.builder("outbox.deadletter")
                        .description("outbox 转入死信的事件数")
                        .register(registry);
                deadLetterCounter = counter;
            }
            counter.increment();
        } catch (Exception e) {
            log.debug("记录 outbox 死信 meter 失败：{}", e.getMessage());
        }
    }

    /** 没有 micrometer 时返回 null，调用方只保留日志。 */
    private MeterRegistry meterRegistry() {
        if (meterRegistryProvider == null) {
            return null;
        }
        try {
            return meterRegistryProvider.getIfAvailable();
        } catch (Exception e) {
            return null;
        }
    }

    /** 只释放自己持有的锁，避免误删其他实例的锁。 */
    private void releaseLock(StringRedisTemplate redis, String lockToken) {
        if (redis == null || lockToken == null) {
            return;
        }
        try {
            if (lockToken.equals(redis.opsForValue().get(LOCK_KEY))) {
                redis.delete(LOCK_KEY);
            }
        } catch (Exception e) {
            log.debug("释放 outbox relay 锁失败：{}", e.getMessage());
        }
    }
}
