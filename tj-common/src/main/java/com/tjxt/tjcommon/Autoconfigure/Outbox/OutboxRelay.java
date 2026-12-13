package com.tjxt.tjcommon.Autoconfigure.Outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * outbox 发布端：定时扫描待发布事件，交给 {@link OutboxPublisher} 发送后标记已发布。
 * <p>发送失败只累加重试次数，下轮继续；业务事务已提交，不会丢事件。</p>
 * <p>多副本部署时用 Redis 抢占式锁保证同一时刻只有一个实例在发布，避免重复投递；
 * 没有 Redis 的服务退化为本地单实例模式。</p>
 */
@Slf4j
public class OutboxRelay {

    private static final String LOCK_KEY = "outbox:relay:lock";

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectProvider<OutboxPublisher> publisherProvider;
    private final ObjectProvider<StringRedisTemplate> redisProvider;
    private final int batchSize;
    private final Duration lockTtl;

    public OutboxRelay(OutboxEventMapper outboxEventMapper,
                       ObjectProvider<OutboxPublisher> publisherProvider,
                       ObjectProvider<StringRedisTemplate> redisProvider,
                       int batchSize,
                       Duration lockTtl) {
        this.outboxEventMapper = outboxEventMapper;
        this.publisherProvider = publisherProvider;
        this.redisProvider = redisProvider;
        this.batchSize = batchSize;
        this.lockTtl = lockTtl;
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
        List<OutboxEvent> pending = outboxEventMapper.selectPending(batchSize);
        for (OutboxEvent event : pending) {
            try {
                publisher.publish(event.getEventType(), event.getPayload());
                outboxEventMapper.markPublished(event.getId());
            } catch (Exception e) {
                outboxEventMapper.markFailed(event.getId());
                log.warn("outbox 发布失败 id={} type={}：{}", event.getId(), event.getEventType(), e.getMessage());
            }
        }
        if (!pending.isEmpty()) {
            log.debug("outbox relay 本轮发布 {} 条", pending.size());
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
