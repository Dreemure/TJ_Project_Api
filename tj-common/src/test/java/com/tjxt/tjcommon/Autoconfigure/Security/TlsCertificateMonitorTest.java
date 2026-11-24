package com.tjxt.tjcommon.Autoconfigure.Security;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 证书到期监控的测试。
 *
 * <p>为什么这项值得单独测：证书过期的表现不是「监控报警」，而是**握手失败**。
 * 如果监控本身写错了（比如把「读不到证书」当成 0 天、或者把过期算成剩余很多天），
 * 它会在最需要它的那一刻给出错误结论，而且没人会发现 —— 直到真的下线。
 */
class TlsCertificateMonitorTest {

    @TempDir
    Path tempDir;

    @Test
    void reportsOkForAFreshlyIssuedCertificate() throws Exception {
        TestPki.issue(tempDir, "auth-service");
        TlsCertificateMonitor monitor = new TlsCertificateMonitor(
                tempDir.resolve("auth-service.crt"), 30);

        TlsCertificateMonitor.CertificateReport report = monitor.report();

        assertThat(report.status()).isEqualTo("OK");
        assertThat(report.subject()).contains("auth-service");
        assertThat(report.notAfter()).isAfter(Instant.now());
        // keytool 生成的是 3650 天有效期，留出足够余量避免跨时区/秒级误差
        assertThat(TlsCertificateMonitor.daysUntil(report.notAfter(), Instant.now()))
                .isGreaterThan(3000);
    }

    @Test
    void reportsUnknownInsteadOfThrowingWhenTheFileIsMissing() {
        // 监控不能自己先挂：证书不在时返回 UNKNOWN，应用照常启动
        TlsCertificateMonitor monitor = new TlsCertificateMonitor(
                tempDir.resolve("does-not-exist.crt"), 30);

        TlsCertificateMonitor.CertificateReport report = monitor.report();

        assertThat(report.status()).isEqualTo("UNKNOWN");
        assertThat(report.notAfter()).isNull();
        assertThat(report.remainingDays()).contains("不存在");
    }

    @Test
    void survivalCheckRunsWithoutBreakingWhenPathIsNull() {
        TlsCertificateMonitor monitor = new TlsCertificateMonitor(null, 30);

        assertThat(monitor.report().status()).isEqualTo("UNKNOWN");
        // 生命周期方法也要能在「没有证书」时安全走完（定时任务会被立刻关掉）
        monitor.afterPropertiesSet();
        monitor.destroy();
    }

    @Test
    void statusBoundariesFollowTheWarnWindow() {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        assertThat(TlsCertificateMonitor.status(90, 30, now.plus(90, ChronoUnit.DAYS), now))
                .isEqualTo("OK");
        assertThat(TlsCertificateMonitor.status(30, 30, now.plus(30, ChronoUnit.DAYS), now))
                .isEqualTo("WARNING");
        assertThat(TlsCertificateMonitor.status(1, 30, now.plus(1, ChronoUnit.DAYS), now))
                .isEqualTo("WARNING");
        // 已过期：必须和「快到期」区分开，告警级别不一样
        assertThat(TlsCertificateMonitor.status(-5, 30, now.minus(5, ChronoUnit.DAYS), now))
                .isEqualTo("EXPIRED");
    }

    @Test
    void gaugeExposesRemainingDaysForAlerting() throws Exception {
        TestPki.issue(tempDir, "auth-service");
        TlsCertificateMonitor monitor = new TlsCertificateMonitor(
                tempDir.resolve("auth-service.crt"), 30);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();

        new TlsMonitorAutoConfiguration().tlsCertificateRemainingDaysBinder(monitor).bindTo(registry);

        // Prometheus 侧可以对这条指标直接写 tls_certificate_remaining_days < 14 的告警
        assertThat(registry.get("tls.certificate.remaining.days").gauge().value())
                .isGreaterThan(3000d);
    }

    @Test
    void actuatorEndpointReturnsReadableFields() throws Exception {
        TestPki.issue(tempDir, "auth-service");
        TlsCertificateMonitor monitor = new TlsCertificateMonitor(
                tempDir.resolve("auth-service.crt"), 30);

        Map<String, Object> body = new TlsCertificateEndpoint(monitor).tls();

        assertThat(body).containsKeys("certificatePath", "subject", "notAfter", "status", "remainingDays");
        assertThat(body.get("status")).isEqualTo("OK");
    }
}
