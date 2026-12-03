package com.tjxt.tjcommon.Autoconfigure.Security;

import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 手工查看公网入口证书的探测结果：{@code GET /actuator/tls-public}。
 *
 * <p>返回的是**最近一次定时探测**的缓存，不会在请求时现连（否则点一下端点就要等一次握手）。
 * 需要立刻刷新时用 {@code ?refresh=true}；注意它同样受单次超时约束。
 *
 * <p>默认不暴露（Boot 只暴露 health）。需要排障时临时加：
 * {@code management.endpoints.web.exposure.include: health,tls-public}。
 */
@Endpoint(id = "tls-public")
public class PublicTlsCertificateEndpoint {

    private final PublicTlsCertificateMonitor monitor;

    /**
     * 创建用于读取 TLS 证书检查结果的管理端点。
     *
     * @param monitor 读取或定期检查 TLS 证书的监测组件
     */
    public PublicTlsCertificateEndpoint(PublicTlsCertificateMonitor monitor) {
        this.monitor = monitor;
    }

    /**
     * 提供公开 TLS 证书检查结果。
     *
     * @param refresh 是否refresh
     * @return 本次操作汇总得到的键值结果
     */
    @ReadOperation
    public Map<String, Object> tlsPublic(boolean refresh) {
        if (refresh) {
            monitor.refreshNow();
        }

        List<Map<String, Object>> items = new ArrayList<>();
        for (PublicTlsCertificateMonitor.EndpointReport report : monitor.reports()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("endpoint", report.endpoint());
            item.put("subject", report.subject());
            item.put("notAfter", report.notAfter() == null ? null : report.notAfter().toString());
            item.put("status", report.status());
            item.put("daysRemaining", report.daysRemaining());
            item.put("error", report.error());
            items.add(item);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("checkedAt", java.time.Instant.now().toString());
        body.put("endpoints", items);
        return body;
    }
}
