package com.tjxt.tjcommon.Autoconfigure.Outbox;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

/**
 * Outbox 发布端。定时扫描待发布事件，等 {@link OutboxPublisher} 确认发布后再更新状态。
 * <p>发送失败按指数退避重试（10s → 1m → 5m → 30m），第 {@value #MAX_ATTEMPTS} 次失败转入
 * outbox_dead_letter 并在原表标记 status = 2；业务事务已提交，不会丢事件。</p>
 * <p>每轮统计已到期的积压条数，超过 {@value #BACKLOG_ALERT_THRESHOLD} 打 error 日志（有 micrometer 时同时记 meter）。</p>
 * <p>有 micrometer 时同时暴露：准死信条数 {@code outbox.pending.retry}、发布耗时
 * {@code outbox.publish.latency}（tag outcome=success/failure）、抢锁失败
 * {@code outbox.lock.failures}、锁校验失败 {@code outbox.lock.lost}。</p>
 * <p>同一服务的副本用 Redis 租约协调扫描。每轮到达时间预算后停止发送新的事件，
 * 确认后回写失败或租约在 I/O 期间到期时仍可能重复投递，消费者按事件编号去重。</p>
 */
@Slf4j
public class OutboxRelay {

    private static final String LOCK_KEY_PREFIX = "outbox:relay:lock:";
    private static final int BATCH_SIZE = 100;
    static final Duration LOCK_TTL = Duration.ofSeconds(30);
    private static final DefaultRedisScript<Long> RELEASE_LOCK = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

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
    private final String lockKey;
    private final long roundBudgetNanos;
    private final Clock clock;
    private final LongSupplier nanoTime;

    /** 最近一轮统计到的到期待发布条数，仅用于 micrometer gauge。 */
    private final AtomicLong dueBacklog = new AtomicLong();

    /** 最近一轮统计到的准死信条数（status=0 且 attempts>=5），仅用于 micrometer gauge。 */
    private final AtomicLong pendingRetry = new AtomicLong();

    private volatile boolean backlogGaugeRegistered;
    private volatile boolean pendingRetryGaugeRegistered;
    private volatile Counter deadLetterCounter;
    private volatile Counter lockFailureCounter;
    private volatile Counter lockLostCounter;
    private volatile Timer successPublishTimer;
    private volatile Timer failurePublishTimer;

    OutboxRelay(OutboxEventMapper outboxEventMapper,
                ObjectProvider<OutboxPublisher> publisherProvider,
                ObjectProvider<StringRedisTemplate> redisProvider,
                ObjectProvider<MeterRegistry> meterRegistryProvider,
                String applicationName,
                Duration roundBudget,
                Clock clock,
                LongSupplier nanoTime) {
        if (roundBudget.isZero() || roundBudget.isNegative() || roundBudget.compareTo(LOCK_TTL) >= 0) {
            throw new IllegalArgumentException("Outbox 单轮时间预算必须大于 0 且小于 Redis 租约");
        }
        this.outboxEventMapper = outboxEventMapper;
        this.publisherProvider = publisherProvider;
        this.redisProvider = redisProvider;
        this.meterRegistryProvider = meterRegistryProvider;
        this.lockKey = LOCK_KEY_PREFIX + applicationName;
        this.roundBudgetNanos = roundBudget.toNanos();
        this.clock = clock;
        this.nanoTime = nanoTime;
    }

    @Scheduled(fixedDelayString = "${tj.outbox.relay-interval-ms:5000}")
    public void relay() {
        OutboxPublisher publisher = publisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
        StringRedisTemplate redis = redisProvider.getIfAvailable();
        String lockToken = redis == null ? null : UUID.randomUUID().toString();
        // 从申请租约前开始计时，把抢锁和数据库查询的耗时也计入本轮预算。
        long roundStartedAt = nanoTime.getAsLong();
        if (redis != null) {
            Boolean acquired = redis.opsForValue().setIfAbsent(lockKey, lockToken, LOCK_TTL);
            if (!Boolean.TRUE.equals(acquired)) {
                recordLockFailure();
                return;
            }
        }
        try {
            relayPending(publisher, roundStartedAt);
        } finally {
            releaseLock(redis, lockToken);
        }
    }

    private void relayPending(OutboxPublisher publisher, long roundStartedAt) {
        reportBacklog(countDue());
        recordPendingRetryGauge(countPendingRetry());

        List<OutboxEvent> pending = outboxEventMapper.selectPending(BATCH_SIZE);
        int markedPublished = 0;
        for (OutboxEvent event : pending) {
            if (Thread.currentThread().isInterrupted() || nanoTime.getAsLong() - roundStartedAt >= roundBudgetNanos) {
                break;
            }
            try {
                publisher.publish(event.getId(), event.getEventType(), event.getPayload());
            } catch (Exception e) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                recordPublishLatency(event, false);
                handleFailure(event, e);
                continue;
            }

            recordPublishLatency(event, true);
            try {
                markedPublished += outboxEventMapper.markPublished(event.getId());
            } catch (Exception e) {
                // 本次发送已确认。保留待发布记录，数据库恢复后按原 id 重发，不消耗发送失败次数。
                log.error("RabbitMQ 已确认，但 Outbox 发布状态回写失败 id={} type={}",
                        event.getId(), event.getEventType(), e);
                break;
            }
        }
        if (!pending.isEmpty()) {
            log.debug("outbox relay 本轮扫描 {} 条，标记已发布 {} 条", pending.size(), markedPublished);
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

    /** 统计准死信失败不影响发布主流程，按 0 处理。 */
    private long countPendingRetry() {
        try {
            return outboxEventMapper.countPendingRetry();
        } catch (Exception e) {
            log.debug("outbox 准死信统计失败：{}", e.getMessage());
            return 0L;
        }
    }

    private void recordPendingRetryGauge(long retry) {
        MeterRegistry registry = meterRegistry();
        if (registry == null) {
            return;
        }
        try {
            pendingRetry.set(retry);
            if (!pendingRetryGaugeRegistered) {
                Gauge.builder("outbox.pending.retry", pendingRetry, AtomicLong::get)
                        .description("outbox 准死信事件数（status=0 且已失败 5 次）")
                        .register(registry);
                pendingRetryGaugeRegistered = true;
            }
        } catch (Exception e) {
            log.debug("记录 outbox 准死信 meter 失败：{}", e.getMessage());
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

    /** 抢锁失败：本轮已有其他实例在发布，本实例直接退出。 */
    private void recordLockFailure() {
        MeterRegistry registry = meterRegistry();
        if (registry == null) {
            return;
        }
        try {
            Counter counter = lockFailureCounter;
            if (counter == null) {
                counter = Counter.builder("outbox.lock.failures")
                        .description("outbox relay 抢占 Redis 锁失败次数")
                        .register(registry);
                lockFailureCounter = counter;
            }
            counter.increment();
        } catch (Exception e) {
            log.debug("记录 outbox 抢锁失败 meter 失败：{}", e.getMessage());
        }
    }

    /** 锁丢失：释放前校验发现锁已过期或被其他实例持有。 */
    private void recordLockLost() {
        MeterRegistry registry = meterRegistry();
        if (registry == null) {
            return;
        }
        try {
            Counter counter = lockLostCounter;
            if (counter == null) {
                counter = Counter.builder("outbox.lock.lost")
                        .description("outbox relay 锁过期或被其他实例接管的次数")
                        .register(registry);
                lockLostCounter = counter;
            }
            counter.increment();
        } catch (Exception e) {
            log.debug("记录 outbox 锁丢失 meter 失败：{}", e.getMessage());
        }
    }

    /** 发布耗时：created_at → 本次发布结束，成功/失败分别记 outcome 标签。 */
    private void recordPublishLatency(OutboxEvent event, boolean success) {
        MeterRegistry registry = meterRegistry();
        if (registry == null) {
            return;
        }
        LocalDateTime createdAt = event.getCreatedAt();
        if (createdAt == null) {
            return;
        }
        try {
            Timer timer = success ? successPublishTimer : failurePublishTimer;
            if (timer == null) {
                timer = Timer.builder("outbox.publish.latency")
                        .description("outbox 事件从落库到发布结束的耗时")
                        .tag("outcome", success ? "success" : "failure")
                        .register(registry);
                if (success) {
                    successPublishTimer = timer;
                } else {
                    failurePublishTimer = timer;
                }
            }
            Duration latency = Duration.between(createdAt, LocalDateTime.now(clock));
            timer.record(latency.isNegative() ? Duration.ZERO : latency);
        } catch (Exception e) {
            log.debug("记录 outbox 发布耗时 meter 失败：{}", e.getMessage());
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

    /** 在同一条 Lua 脚本中检查令牌并删除锁，避免检查后锁过期时误删其它实例的新锁。 */
    private void releaseLock(StringRedisTemplate redis, String lockToken) {
        if (redis == null || lockToken == null) {
            return;
        }
        try {
            Long released = redis.execute(RELEASE_LOCK, List.of(lockKey), lockToken);
            if (!Long.valueOf(1L).equals(released)) {
                recordLockLost();
            }
        } catch (Exception e) {
            log.debug("释放 outbox relay 锁失败：{}", e.getMessage());
        }
    }
}
