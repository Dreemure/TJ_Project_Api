package com.tjxt.tjgateway.Config;

import com.tjxt.tjcommon.Security.SecurityAuditMetrics;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 网关审计事件指标注册。
 */
@Configuration
public class SecurityAuditMetricsConfig {

    @Bean(initMethod = "register", destroyMethod = "unregister")
    public SecurityAuditMetrics securityAuditMetrics(MeterRegistry meterRegistry) {
        return new SecurityAuditMetrics(meterRegistry);
    }
}
