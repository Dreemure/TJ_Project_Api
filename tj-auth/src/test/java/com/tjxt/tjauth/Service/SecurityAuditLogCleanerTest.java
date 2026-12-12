package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.AuditProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SecurityAuditLogCleanerTest {

    private ISecurityAuditLogService auditLogService;
    private AuditProperties properties;
    private SecurityAuditLogCleaner cleaner;

    @BeforeEach
    void setUp() {
        auditLogService = mock(ISecurityAuditLogService.class);
        properties = new AuditProperties();
        properties.getRetention().setDays(30);
        properties.getRetention().setBatchSize(2);
        properties.getRetention().setMaxBatchesPerRun(3);
        cleaner = new SecurityAuditLogCleaner(auditLogService, properties);
    }

    @Test
    void deletesInBatchesAndStopsWhenPartialBatch() {
        when(auditLogService.deleteBefore(any(), eq(2))).thenReturn(2, 2, 1);
        LocalDateTime before = LocalDateTime.now();

        cleaner.cleanup();

        LocalDateTime after = LocalDateTime.now();
        @SuppressWarnings("unchecked")
        ArgumentCaptor<LocalDateTime> threshold = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(auditLogService, times(3)).deleteBefore(threshold.capture(), eq(2));
        assertFalse(threshold.getValue().isBefore(before.minusDays(30).minusSeconds(1)));
        assertFalse(threshold.getValue().isAfter(after.minusDays(30).plusSeconds(1)));
    }

    @Test
    void stopsWhenFirstBatchSmallerThanBatchSize() {
        when(auditLogService.deleteBefore(any(), eq(2))).thenReturn(1);

        cleaner.cleanup();

        verify(auditLogService, times(1)).deleteBefore(any(), eq(2));
    }

    @Test
    void failureIsSwallowed() {
        when(auditLogService.deleteBefore(any(), eq(2))).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> cleaner.cleanup());
        verify(auditLogService, times(1)).deleteBefore(any(), eq(2));
    }

    @Test
    void configuredDaysAndLimitAreUsed() {
        properties.getRetention().setDays(7);
        when(auditLogService.deleteBefore(any(), eq(2))).thenReturn(0);

        cleaner.cleanup();

        ArgumentCaptor<LocalDateTime> threshold = ArgumentCaptor.forClass(LocalDateTime.class);
        verify(auditLogService).deleteBefore(threshold.capture(), eq(2));
        assertTrue(threshold.getValue().isAfter(LocalDateTime.now().minusDays(7).minusSeconds(5)));
        assertTrue(threshold.getValue().isBefore(LocalDateTime.now().minusDays(7).plusSeconds(5)));
    }
}
