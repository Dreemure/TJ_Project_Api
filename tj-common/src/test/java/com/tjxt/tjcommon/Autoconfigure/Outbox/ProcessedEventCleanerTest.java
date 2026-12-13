package com.tjxt.tjcommon.Autoconfigure.Outbox;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * processed_event 清理测试：保留天数、分批、关闭开关。
 */
class ProcessedEventCleanerTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-13T04:20:00Z"), ZoneOffset.UTC);

    @Test
    void deletesRowsOlderThanRetention() {
        ProcessedEventMapper mapper = mock(ProcessedEventMapper.class);
        when(mapper.deleteBefore(any(LocalDateTime.class), eq(ProcessedEventCleaner.BATCH_SIZE))).thenReturn(3);

        new ProcessedEventCleaner(mapper, 7, CLOCK).clean();

        ArgumentCaptor<LocalDateTime> cutoff = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(mapper).deleteBefore(cutoff.capture(), eq(ProcessedEventCleaner.BATCH_SIZE));
        assertEquals(LocalDateTime.now(CLOCK).minusDays(7), cutoff.getValue());
    }

    @Test
    void keepsDeletingInBatchesUntilShortBatch() {
        ProcessedEventMapper mapper = mock(ProcessedEventMapper.class);
        when(mapper.deleteBefore(any(LocalDateTime.class), eq(ProcessedEventCleaner.BATCH_SIZE)))
                .thenReturn(ProcessedEventCleaner.BATCH_SIZE, 5);

        new ProcessedEventCleaner(mapper, 7, CLOCK).clean();

        verify(mapper, times(2)).deleteBefore(any(LocalDateTime.class), eq(ProcessedEventCleaner.BATCH_SIZE));
    }

    @Test
    void stopsAtMaxRoundsPerRun() {
        ProcessedEventMapper mapper = mock(ProcessedEventMapper.class);
        when(mapper.deleteBefore(any(LocalDateTime.class), eq(ProcessedEventCleaner.BATCH_SIZE)))
                .thenReturn(ProcessedEventCleaner.BATCH_SIZE);

        new ProcessedEventCleaner(mapper, 7, CLOCK).clean();

        verify(mapper, times(ProcessedEventCleaner.MAX_ROUNDS))
                .deleteBefore(any(LocalDateTime.class), eq(ProcessedEventCleaner.BATCH_SIZE));
    }

    @Test
    void retentionZeroDisablesCleanup() {
        ProcessedEventMapper mapper = mock(ProcessedEventMapper.class);

        new ProcessedEventCleaner(mapper, 0, CLOCK).clean();

        verifyNoInteractions(mapper);
    }

    @Test
    void negativeRetentionAlsoDisablesCleanup() {
        ProcessedEventMapper mapper = mock(ProcessedEventMapper.class);

        new ProcessedEventCleaner(mapper, -1, CLOCK).clean();

        verifyNoInteractions(mapper);
    }
}
