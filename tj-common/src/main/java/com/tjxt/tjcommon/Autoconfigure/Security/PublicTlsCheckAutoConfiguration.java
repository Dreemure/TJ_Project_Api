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

/**
 * 公网入口证书定时检查的自动配置。
 *
 * <p>默认关闭（{@code tj.security.public-tls.enabled=false}）：没有配置探测端点时，
 * 不应该有任何对外网络连接。
 *
 * <p>启用示例（放在某个服务或专门的巡检服务里）：
 * <pre>
 * tj:
 *   security:
 *     public-tls:
 *       enabled: true
 *       endpoints:
 *         - api.example.com:443
 *         - portal.example.com:443
 *         # 集群内直连控制器，避免为探测打通公网出口
 *         - ingress-nginx-controller.ingress-nginx.svc:443@api.example.com
 * </pre>
 */
@AutoConfiguration
@ConditionalOnClass({Endpoint.class, MeterRegistry.class})
@ConditionalOnProperty(name = "tj.security.public-tls.enabled", havingValue = "true")
@EnableConfigurationProperties(PublicTlsCheckProperties.class)
public class PublicTlsCheckAutoConfiguration {

    /**
     * 向 Spring 容器提供公开TLS证书monitor。
     *
     * @param properties 可绑定的组件配置
     * @return 公开TLS证书monitor
     */
    @Bean
    @ConditionalOnMissingBean
    public PublicTlsCertificateMonitor publicTlsCertificateMonitor(PublicTlsCheckProperties properties) {
        return new PublicTlsCertificateMonitor(properties);
    }

    /**
     * 向 Spring 容器提供公开TLS证书endpoint。
     *
     * @param monitor 读取或定期检查 TLS 证书的监测组件
     * @return 公开TLS证书endpoint
     */
    @Bean
    @ConditionalOnMissingBean
    public PublicTlsCertificateEndpoint publicTlsCertificateEndpoint(PublicTlsCertificateMonitor monitor) {
        return new PublicTlsCertificateEndpoint(monitor);
    }

    /**
     * 指标：{@code tls_public_certificate_remaining_days{endpoint="..."}}。
     *
     * <p>只读缓存 —— 网络 I/O 在定时线程里，抓取时不做任何连接。
     * 还没测到结果时返回 -1（明确区别于 0 天）。
     * @param monitor 读取或定期检查 TLS 证书的监测组件
     * @param properties 可绑定的组件配置
     * @return meterbinder
     */
    @Bean
    public MeterBinder publicTlsCertificateRemainingDaysBinder(PublicTlsCertificateMonitor monitor,
                                                               PublicTlsCheckProperties properties) {
        return registry -> properties.getEndpoints().forEach(endpoint -> Gauge
                .builder("tls.public.certificate.remaining.days", monitor,
                        m -> remainingDays(m, endpoint))
                .tag("endpoint", endpoint)
                .description("公网入口证书剩余有效天数，负数表示已过期或暂时不可达")
                .register(registry));
    }

    private static double remainingDays(PublicTlsCertificateMonitor monitor, String endpoint) {
        PublicTlsCertificateMonitor.EndpointReport report = monitor.reportOf(endpoint);
        if (report == null || report.notAfter() == null) {
            return -1;
        }
        return java.time.Duration.between(java.time.Instant.now(), report.notAfter()).toDays();
    }
}
