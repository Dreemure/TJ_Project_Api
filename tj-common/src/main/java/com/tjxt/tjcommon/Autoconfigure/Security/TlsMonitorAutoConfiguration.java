package com.tjxt.tjcommon.Autoconfigure.Security;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

import java.nio.file.Path;

/**
 * 证书到期监控的自动配置：只在**真的启用了 TLS** 时才装配。
 *
 * <p>条件写 {@code server.ssl.enabled=true} 而不是「探测到证书」，是因为前者是最终生效的事实：
 * 自动探测、Nacos 占位符、显式开关三条路径最后都会落到这个键上。
 * 没开 TLS 的环境（本地默认、明文回退）不会多出任何 bean。
 */
@AutoConfiguration
@ConditionalOnClass({Endpoint.class, MeterRegistry.class})
@ConditionalOnProperty(name = "server.ssl.enabled", havingValue = "true")
@EnableConfigurationProperties(TlsMonitorProperties.class)
public class TlsMonitorAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public TlsCertificateMonitor tlsCertificateMonitor(TlsMonitorProperties properties) {
        String path = properties.getCertificatePath();
        return new TlsCertificateMonitor(path == null || path.isBlank() ? null : Path.of(path),
                properties.getWarnBeforeDays());
    }

    @Bean
    @ConditionalOnMissingBean
    public TlsCertificateEndpoint tlsCertificateEndpoint(TlsCertificateMonitor monitor) {
        return new TlsCertificateEndpoint(monitor);
    }

    /**
     * 指标：{@code tls_certificate_remaining_days}。
     *
     * <p>为什么用 gauge 而不是在启动时算一次：到达期是**时间**在推进，值必须随抓取变化；
     * 而且 Prometheus 侧可以直接对 gauge 做 {@code < 14} 的告警规则，比看日志可靠。
     */
    @Bean
    public MeterBinder tlsCertificateRemainingDaysBinder(TlsCertificateMonitor monitor) {
        return registry -> Gauge
                .builder("tls.certificate.remaining.days", monitor, TlsMonitorAutoConfiguration::remainingDays)
                .description("内部 TLS 证书剩余有效天数，负数表示已过期")
                .register(registry);
    }

    private static double remainingDays(TlsCertificateMonitor monitor) {
        TlsCertificateMonitor.CertificateReport report = monitor.report();
        if (report.notAfter() == null) {
            return -1;   // 读不到证书时给一个明确的负值，而不是 0（0 会被误读成「今天到期」）
        }
        return java.time.Duration.between(java.time.Instant.now(), report.notAfter()).toDays();
    }
}
