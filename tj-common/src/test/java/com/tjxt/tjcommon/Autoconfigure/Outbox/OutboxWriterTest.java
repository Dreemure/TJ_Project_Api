package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OutboxWriterTest {

    @Mock
    private OutboxEventMapper outboxEventMapper;

    @Test
    void appendsPendingEvent() {
        new OutboxWriter(outboxEventMapper).append("payment", "1001", "pay.success", "{\"orderId\":1001}");

        ArgumentCaptor<OutboxEvent> captor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventMapper).insert(captor.capture());
        OutboxEvent event = captor.getValue();
        assertEquals("payment", event.getAggregateType());
        assertEquals("1001", event.getAggregateId());
        assertEquals("pay.success", event.getEventType());
        assertEquals("{\"orderId\":1001}", event.getPayload());
        assertEquals(0, event.getStatus());
        assertEquals(0, event.getAttempts());
        assertNull(event.getNextAttemptAt());
        assertNotNull(event.getCreatedAt());
    }
}
