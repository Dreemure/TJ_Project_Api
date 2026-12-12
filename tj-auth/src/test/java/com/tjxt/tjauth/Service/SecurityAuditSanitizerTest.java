package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Entity.SecurityAuditLog;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityAuditSanitizerTest {

    @Test
    void masksAccountWithExistingRule() {
        assertEquals("138****5678", SecurityAuditSanitizer.toEntity(
                event("login_failed", "13812345678", null)).getAccount());
        assertEquals("***", SecurityAuditSanitizer.toEntity(
                event("login_failed", "1234567", null)).getAccount());
        assertNull(SecurityAuditSanitizer.toEntity(event("forbidden", null, null)).getAccount());
    }

    @Test
    void redactsJsonSecrets() {
        String detail = "{\"password\":\"p@ss\",\"token\":\"abc\","
                + "\"refresh_token\":\"r1\",\"note\":\"ok\"}";

        String redacted = SecurityAuditSanitizer.redact(detail);

        assertFalse(redacted.contains("p@ss"));
        assertFalse(redacted.contains("abc"));
        assertFalse(redacted.contains("r1"));
        assertTrue(redacted.contains("\"password\":\"***\""));
        assertTrue(redacted.contains("\"note\":\"ok\""));
    }

    @Test
    void redactsKeyValueSecrets() {
        String redacted = SecurityAuditSanitizer.redact("password=p@ss token:abc user=ok");

        assertFalse(redacted.contains("p@ss"));
        assertFalse(redacted.contains("abc"));
        assertTrue(redacted.contains("password=***"));
        assertTrue(redacted.contains("token=***"));
        assertTrue(redacted.contains("user=ok"));
    }

    @Test
    void truncatesLongFields() {
        SecurityAuditLog entity = SecurityAuditSanitizer.toEntity(
                event("e".repeat(80), "13812345678", "d".repeat(3000)));

        assertEquals(64, entity.getEvent().length());
        assertEquals(SecurityAuditSanitizer.MAX_DETAIL_LENGTH, entity.getDetail().length());
        assertTrue(entity.getDetail().endsWith("..."));
    }

    @Test
    void defaultsCreatedAtWhenMissing() {
        SecurityAuditLog entity = SecurityAuditSanitizer.toEntity(
                new SecurityAuditEvent("login_failed", null, null, null, null, null));

        assertTrue(entity.getCreatedAt() != null);
    }

    private static SecurityAuditEvent event(String event, String account, String detail) {
        return new SecurityAuditEvent(event, account, detail, null, null, LocalDateTime.now());
    }
}
