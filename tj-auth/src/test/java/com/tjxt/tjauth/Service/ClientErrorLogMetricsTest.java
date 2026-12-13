package com.tjxt.tjauth.Service;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ClientErrorLogMetricsTest {

    private IClientErrorLogService clientErrorLogService;
    private SimpleMeterRegistry registry;
    private ClientErrorLogMetrics metrics;

    @BeforeEach
    void setUp() {
        clientErrorLogService = mock(IClientErrorLogService.class);
        registry = new SimpleMeterRegistry();
        metrics = new ClientErrorLogMetrics(clientErrorLogService, registry);
    }

    @Test
    void refreshRowsPublishesTableSizeAsGauge() {
        when(clientErrorLogService.countAll()).thenReturn(42L);

        metrics.refreshRows();

        assertEquals(42L, metrics.cachedRows());
        assertEquals(42.0, registry.get(ClientErrorLogMetrics.ROWS_GAUGE).gauge().value());
    }

    @Test
    void recordCleanupCountsDeletedRowsAndRefreshesGauge() {
        when(clientErrorLogService.countAll()).thenReturn(60L);

        metrics.recordCleanup(40L);

        assertEquals(60L, metrics.cachedRows());
        assertEquals(60.0, registry.get(ClientErrorLogMetrics.ROWS_GAUGE).gauge().value());
        assertEquals(40.0, registry.get(ClientErrorLogMetrics.CLEANUP_DELETED_COUNTER).counter().count());
    }

    @Test
    void refreshFailureKeepsLastKnownValue() {
        when(clientErrorLogService.countAll()).thenReturn(7L, 0L);

        metrics.refreshRows();
        when(clientErrorLogService.countAll()).thenThrow(new RuntimeException("db down"));

        assertDoesNotThrow(() -> metrics.refreshRows());
        assertEquals(7L, metrics.cachedRows());
    }

    @Test
    void cleanupWithoutDeletedRowsDoesNotIncrementCounter() {
        when(clientErrorLogService.countAll()).thenReturn(0L);

        metrics.recordCleanup(0L);

        assertEquals(0.0, registry.get(ClientErrorLogMetrics.CLEANUP_DELETED_COUNTER).counter().count());
    }
}
