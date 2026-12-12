package com.tjxt.tjcommon.Autoconfigure.Outbox;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * outbox 写入端：必须在业务事务内调用，业务数据与事件要么一起成功、要么一起回滚。
 */
@Component
@RequiredArgsConstructor
public class OutboxWriter {

    private final OutboxEventMapper outboxEventMapper;

    /**
     * 追加一条待发布事件。
     *
     * @param aggregateType 聚合类型（order/payment/coupon/user…）
     * @param aggregateId   聚合 id
     * @param eventType     事件类型，同时作为 routing key
     * @param payload       事件 JSON
     */
    public void append(String aggregateType, String aggregateId, String eventType, String payload) {
        OutboxEvent event = new OutboxEvent();
        event.setAggregateType(aggregateType);
        event.setAggregateId(aggregateId);
        event.setEventType(eventType);
        event.setPayload(payload);
        event.setStatus(0);
        event.setRetryCount(0);
        event.setCreatedAt(LocalDateTime.now());
        event.setUpdatedAt(LocalDateTime.now());
        outboxEventMapper.insert(event);
    }
}
