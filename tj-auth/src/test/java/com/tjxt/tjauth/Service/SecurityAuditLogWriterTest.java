package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.AuditProperties;
import com.tjxt.tjauth.Entity.SecurityAuditLog;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class SecurityAuditLogWriterTest {

    private ISecurityAuditLogService auditLogService;
    private AuditProperties properties;
    private SimpleMeterRegistry registry;
    private SecurityAuditLogWriter writer;

    @BeforeEach
    void setUp() {
        auditLogService = mock(ISecurityAuditLogService.class);
        properties = new AuditProperties();
        registry = new SimpleMeterRegistry();
        writer = new SecurityAuditLogWriter(auditLogService, properties, registry);
        writer.init();
    }

    @AfterEach
    void tearDown() {
        writer.destroy();
    }

    @Test
    void persistMasksAndWritesBatch() {
        SecurityAuditEvent event = new SecurityAuditEvent("login_locked", "13812345678",
                "{\"password\":\"p@ss\",\"failures\":5}", "1.2.3.4", "JUnit",
                LocalDateTime.now());
        SecurityAuditEvent second = new SecurityAuditEvent("rate_limited", null,
                "{\"endpoint\":\"login\"}", null, null, LocalDateTime.now());

        assertTrue(writer.persist(List.of(event, second)));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<SecurityAuditLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(auditLogService).saveBatch(captor.capture());
        assertEquals(2, captor.getValue().size());
        SecurityAuditLog saved = captor.getValue().getFirst();
        assertEquals("login_locked", saved.getEvent());
        assertEquals("138****5678", saved.getAccount());
        assertFalse(saved.getDetail().contains("p@ss"));
        assertTrue(saved.getDetail().contains("\"password\":\"***\""));
        assertEquals("1.2.3.4", saved.getIp());
        assertEquals("JUnit", saved.getUserAgent());
    }

    @Test
    void persistReturnsFalseAndCountsFailureOnDbError() {
        doThrow(new RuntimeException("db down")).when(auditLogService).saveBatch(anyList());

        boolean result = writer.persist(List.of(
                new SecurityAuditEvent("login_failed", "13812345678", null, null, null, LocalDateTime.now())));

        assertFalse(result);
        assertEquals(1.0, registry.get("security.audit.persist.failures").counter().count());
    }

    @Test
    void queueOverflowDropsAndCounts() {
        AuditProperties small = new AuditProperties();
        small.getWriter().setQueueCapacity(1);
        SecurityAuditLogWriter bounded = new SecurityAuditLogWriter(auditLogService, small, registry);
        bounded.init();
        try {
            bounded.onAuditEvent(new SecurityAuditEvent("login_failed", null, null, null, null, LocalDateTime.now()));
            bounded.onAuditEvent(new SecurityAuditEvent("login_locked", null, null, null, null, LocalDateTime.now()));

            assertEquals(1.0, registry.get("security.audit.events.dropped").counter().count());
        } finally {
            bounded.destroy();
        }
    }
}
