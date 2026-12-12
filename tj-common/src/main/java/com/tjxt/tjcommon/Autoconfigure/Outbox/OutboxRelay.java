package com.tjxt.tjcommon.Autoconfigure.Outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/**
 * outbox 发布端：定时扫描待发布事件，交给 {@link OutboxPublisher} 发送后标记已发布。
 * <p>发送失败只累加重试次数，下轮继续；业务事务已提交，不会丢事件。</p>
 */
@Slf4j
public class OutboxRelay {

    private final OutboxEventMapper outboxEventMapper;
    private final ObjectProvider<OutboxPublisher> publisherProvider;
    private final int batchSize;

    public OutboxRelay(OutboxEventMapper outboxEventMapper,
                       ObjectProvider<OutboxPublisher> publisherProvider,
                       int batchSize) {
        this.outboxEventMapper = outboxEventMapper;
        this.publisherProvider = publisherProvider;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${tj.outbox.relay-interval-ms:5000}")
    public void relay() {
        OutboxPublisher publisher = publisherProvider.getIfAvailable();
        if (publisher == null) {
            return;
        }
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
}
