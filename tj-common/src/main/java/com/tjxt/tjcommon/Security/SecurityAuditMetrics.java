package com.tjxt.tjcommon.Security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 安全审计事件指标：按事件类型累计到 {@code security.audit.events}。
 */
public class SecurityAuditMetrics implements SecurityAuditListener {

    private final MeterRegistry meterRegistry;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    /**
     * @param meterRegistry Micrometer 注册表
     */
    public SecurityAuditMetrics(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /** 注册到安全审计事件总线，由容器在启动时调用。 */
    public void register() {
        SecurityAudit.addListener(this);
    }

    /** 从事件总线移除，由容器在关闭时调用。 */
    public void unregister() {
        SecurityAudit.removeListener(this);
    }

    @Override
    public void onAuditEvent(SecurityAuditEvent event) {
        if (event.event() == null) {
            return;
        }
        counters.computeIfAbsent(event.event(), name -> Counter.builder("security.audit.events")
                .description("安全审计事件数量")
                .tag("event", name)
                .register(meterRegistry))
                .increment();
    }
}
