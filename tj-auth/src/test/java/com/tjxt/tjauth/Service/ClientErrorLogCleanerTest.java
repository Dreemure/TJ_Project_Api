package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.ClientErrorProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ClientErrorLogCleanerTest {

    private IClientErrorLogService clientErrorLogService;
    private ClientErrorProperties properties;
    private ClientErrorLogMetrics metrics;
    private ClientErrorLogCleaner cleaner;

    @BeforeEach
    void setUp() {
        clientErrorLogService = mock(IClientErrorLogService.class);
        metrics = mock(ClientErrorLogMetrics.class);
        properties = new ClientErrorProperties();
        properties.setRetentionDays(30);
        properties.setBatchSize(2);
        properties.setMaxBatchesPerRun(3);
        cleaner = new ClientErrorLogCleaner(clientErrorLogService, properties, metrics);
    }

    @Test
    void deletesInBatchesAndStopsWhenPartialBatch() {
        when(clientErrorLogService.deleteBefore(any(), eq(2))).thenReturn(2, 2, 1);
        LocalDateTime before = LocalDateTime.now();

        cleaner.cleanup();

        LocalDateTime after = LocalDateTime.now();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LocalDateTime> threshold = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(clientErrorLogService, times(3)).deleteBefore(threshold.capture(), eq(2));
        // 保留期按配置 30 天：截止时间应落在 before - 30d ~ after - 30d 之间（容忍毫秒级误差）
        assertFalse(threshold.getValue().isBefore(before.minusDays(30).minusSeconds(1)));
        assertFalse(threshold.getValue().isAfter(after.minusDays(30).plusSeconds(1)));
        verify(metrics).recordCleanup(5L);
    }

    @Test
    void stopsWhenFirstBatchSmallerThanBatchSize() {
        when(clientErrorLogService.deleteBefore(any(), eq(2))).thenReturn(1);

        cleaner.cleanup();

        verify(clientErrorLogService, times(1)).deleteBefore(any(), eq(2));
    }

    @Test
    void stopsAtMaxBatchesPerRun() {
        when(clientErrorLogService.deleteBefore(any(), eq(2))).thenReturn(2);

        cleaner.cleanup();

        verify(clientErrorLogService, times(3)).deleteBefore(any(), eq(2));
        verify(metrics).recordCleanup(6L);
    }

    @Test
    void usesConfiguredRetentionDays() {
        properties.setRetentionDays(7);
        when(clientErrorLogService.deleteBefore(any(), eq(2))).thenReturn(0);

        cleaner.cleanup();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LocalDateTime> threshold = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(clientErrorLogService).deleteBefore(threshold.capture(), eq(2));
        assertTrue(threshold.getValue().isAfter(LocalDateTime.now().minusDays(7).minusSeconds(5)));
        assertTrue(threshold.getValue().isBefore(LocalDateTime.now().minusDays(7).plusSeconds(5)));
    }

    @Test
    void clampsNonPositiveRetentionAndBatchConfig() {
        properties.setRetentionDays(0);
        properties.setBatchSize(0);
        properties.setMaxBatchesPerRun(0);
        when(clientErrorLogService.deleteBefore(any(), eq(1))).thenReturn(0);

        cleaner.cleanup();

        @SuppressWarnings("unchecked")
        ArgumentCaptor<LocalDateTime> threshold = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(clientErrorLogService).deleteBefore(threshold.capture(), eq(1));
        // retention-days <= 0 时按 1 天兜底，避免把全表删空
        assertTrue(threshold.getValue().isAfter(LocalDateTime.now().minusDays(1).minusSeconds(5)));
        assertTrue(threshold.getValue().isBefore(LocalDateTime.now().minusDays(1).plusSeconds(5)));
    }

    @Test
    void failureIsSwallowed() {
        when(clientErrorLogService.deleteBefore(any(), anyInt())).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> cleaner.cleanup());
        verify(clientErrorLogService, times(1)).deleteBefore(any(), anyInt());
        verify(metrics, never()).recordCleanup(anyLong());
    }
}
