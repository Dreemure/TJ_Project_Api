package com.tjxt.tjcommon.Security;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 安全审计日志格式与脱敏。
 */
class SecurityAuditTest {

    private final Logger logger = (Logger) LoggerFactory.getLogger(SecurityAudit.class);
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void setUp() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        logger.detachAppender(appender);
    }

    @Test
    void loginFailedMasksAccount() {
        SecurityAudit.loginFailed("13812345678");

        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=login_failed account=138****5678");
    }

    @Test
    void loginLockedCarriesFailures() {
        SecurityAudit.loginLocked("13812345678", 5);

        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=login_locked account=138****5678 failures=5");
    }

    @Test
    void rateLimitedCarriesEndpointAndLimit() {
        SecurityAudit.rateLimited("login", "127.0.0.1", 30);

        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=rate_limited endpoint=login client=127.0.0.1 limit=30/min");
    }

    @Test
    void shortAccountIsFullyMasked() {
        SecurityAudit.loginFailed("1234567");

        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=login_failed account=***");
    }

    @Test
    void loginSucceededIsInfoWithMaskedAccount() {
        SecurityAudit.loginSucceeded("13812345678", 42L);

        assertThat(infos()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=login_succeeded account=138****5678 userId=42");
    }

    @Test
    void refreshRejectedCarriesReason() {
        SecurityAudit.refreshRejected("reused_or_revoked", 42L);

        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=refresh_rejected reason=reused_or_revoked userId=42");
    }

    @Test
    void forbiddenCarriesMethodAndPath() {
        SecurityAudit.forbidden("POST", "/user/v2/users/1", 2L);

        assertThat(warnings()).singleElement()
                .extracting(ILoggingEvent::getFormattedMessage)
                .isEqualTo("security audit event=forbidden method=POST path=/user/v2/users/1 roleId=2");
    }

    private java.util.List<ILoggingEvent> infos() {
        return appender.list.stream().filter(event -> event.getLevel() == Level.INFO).toList();
    }

    private java.util.List<ILoggingEvent> warnings() {
        return appender.list.stream().filter(event -> event.getLevel() == Level.WARN).toList();
    }
}
