package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotentConsumerTest {

    @Mock
    private ProcessedEventMapper processedEventMapper;

    @Test
    void returnsTrueOnFirstConsume() {
        when(processedEventMapper.insert(any(ProcessedEvent.class))).thenReturn(1);

        assertTrue(new IdempotentConsumer(processedEventMapper).tryConsume("42"));
    }

    @Test
    void returnsFalseOnDuplicateEvent() {
        doThrow(new DuplicateKeyException("dup")).when(processedEventMapper).insert(any(ProcessedEvent.class));

        assertFalse(new IdempotentConsumer(processedEventMapper).tryConsume("42"));
    }

    @Test
    void blankEventIdIsTreatedAsFirstConsume() {
        assertTrue(new IdempotentConsumer(processedEventMapper).tryConsume(" "));
    }
}
