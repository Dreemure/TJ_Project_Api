package com.tjxt.tjcommon.Autoconfigure.Outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

/**
 * 消费端幂等：eventId 唯一，插入成功才处理；重复投递直接跳过。
 * <p>处理逻辑必须与 tryConsume 在同一事务里，失败时标记回滚、消息可重投。</p>
 */
@Component
@RequiredArgsConstructor
public class IdempotentConsumer {

    private final ProcessedEventMapper processedEventMapper;

    /**
     * 尝试登记事件。
     *
     * @param eventId 事件唯一 id
     * @return true 表示首次处理，可以继续；false 表示已处理过，跳过
     */
    @Transactional
    public boolean tryConsume(String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return true;
        }
        ProcessedEvent processed = new ProcessedEvent();
        processed.setEventId(eventId);
        processed.setProcessedAt(LocalDateTime.now());
        try {
            processedEventMapper.insert(processed);
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }

    /**
     * 尝试登记事件（业务命名空间版）：唯一键为 {@code service/eventType/eventId}。
     * <p>同一个 outboxEventId 在同一个 service + eventType 下只消费一次，不同业务互不影响。</p>
     *
     * @param service   业务服务，如 trade、learning
     * @param eventType 事件类型，如 pay.success、pay.refund.success、order.pay
     * @param eventId   outbox 事件 id（消息头 {@code outboxEventId}）
     * @return true 表示首次处理，可以继续；false 表示已处理过，跳过
     */
    @Transactional
    public boolean tryConsume(String service, String eventType, String eventId) {
        if (eventId == null || eventId.isBlank()) {
            return true;
        }
        return tryConsume(service + "/" + eventType + "/" + eventId);
    }
}
