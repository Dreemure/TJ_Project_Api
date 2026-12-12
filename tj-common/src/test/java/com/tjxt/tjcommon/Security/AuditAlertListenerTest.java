package com.tjxt.tjcommon.Security;

import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link AuditAlertListener} 的告警阈值与冷却行为。
 */
class AuditAlertListenerTest {

    private SecurityAuditEvent event(String type, String detail) {
        return new SecurityAuditEvent(type, "139****0001", detail, null, null, LocalDateTime.now());
    }

    @Test
    void loginFailureSpikeFiresOnceWithinCooldown() {
        AuditAlertListener listener = new AuditAlertListener(true, 3, 20, 10, 10, 300, 60);

        for (int i = 0; i < 3; i++) {
            listener.onAuditEvent(event("login_failed", null));
        }
        assertEquals(1, listener.alerts());

        for (int i = 0; i < 2; i++) {
            listener.onAuditEvent(event("login_failed", null));
        }
        assertEquals(1, listener.alerts());
    }

    @Test
    void loginFailureBelowThresholdDoesNotAlert() {
        AuditAlertListener listener = new AuditAlertListener(true, 3, 20, 10, 10, 300, 60);

        listener.onAuditEvent(event("login_failed", null));
        listener.onAuditEvent(event("login_failed", null));

        assertEquals(0, listener.alerts());
    }

    @Test
    void cooldownExpiryAllowsSecondAlert() {
        AuditAlertListener listener = new AuditAlertListener(true, 2, 20, 10, 10, 300, 0);

        listener.onAuditEvent(event("login_failed", null));
        listener.onAuditEvent(event("login_failed", null));
        listener.onAuditEvent(event("login_failed", null));

        assertEquals(2, listener.alerts());
    }

    @Test
    void refreshReusedAlwaysAlerts() {
        AuditAlertListener listener = new AuditAlertListener(true, 10, 20, 10, 10, 300, 60);

        listener.onAuditEvent(event("refresh_reused", "{\"userId\":42}"));
        listener.onAuditEvent(event("refresh_reused", "{\"userId\":42}"));

        assertEquals(2, listener.alerts());
    }

    @Test
    void forbiddenSpikeAlerts() {
        AuditAlertListener listener = new AuditAlertListener(true, 10, 2, 10, 10, 300, 60);

        listener.onAuditEvent(event("forbidden", "{\"method\":\"GET\",\"path\":\"/x\",\"roleId\":2}"));
        listener.onAuditEvent(event("forbidden", "{\"method\":\"GET\",\"path\":\"/x\",\"roleId\":2}"));

        assertEquals(1, listener.alerts());
    }

    @Test
    void rateLimitedSpikeAlerts() {
        AuditAlertListener listener = new AuditAlertListener(true, 10, 20, 2, 10, 300, 60);

        listener.onAuditEvent(event("rate_limited", "{\"endpoint\":\"login\",\"client\":\"1.2.3.4\",\"limit\":30}"));
        listener.onAuditEvent(event("rate_limited", "{\"endpoint\":\"login\",\"client\":\"1.2.3.4\",\"limit\":30}"));

        assertEquals(1, listener.alerts());
    }

    @Test
    void refreshRejectedSpikeAlerts() {
        AuditAlertListener listener = new AuditAlertListener(true, 10, 20, 10, 2, 300, 60);

        listener.onAuditEvent(event("refresh_rejected", "{\"reason\":\"used_or_revoked\",\"userId\":7}"));
        listener.onAuditEvent(event("refresh_rejected", "{\"reason\":\"used_or_revoked\",\"userId\":7}"));

        assertEquals(1, listener.alerts());
    }

    @Test
    void disabledListenerIgnoresEvents() {
        AuditAlertListener listener = new AuditAlertListener(false, 1, 1, 10, 10, 300, 60);

        listener.onAuditEvent(event("login_failed", null));
        listener.onAuditEvent(event("refresh_reused", null));

        assertEquals(0, listener.alerts());
    }
}
