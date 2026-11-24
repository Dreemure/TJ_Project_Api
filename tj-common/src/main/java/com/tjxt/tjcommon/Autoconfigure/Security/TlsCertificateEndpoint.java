package com.tjxt.tjcommon.Autoconfigure.Security;

import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 手工查看当前内部 TLS 证书状态：{@code GET /actuator/tls}。
 *
 * <p>默认不暴露（Boot 只暴露 health）。需要时在配置里加
 * {@code management.endpoints.web.exposure.include: health,tls}；
 * 运维排查时也可以只做一次端口转发去看，不必常开。
 *
 * <p>示例输出：
 * <pre>
 * {
 *   "certificatePath": "/app/keys/auth-service.crt",
 *   "subject": "CN=auth-service",
 *   "notAfter": "2026-02-22T10:00:00Z",
 *   "status": "OK",
 *   "remainingDays": "90 天"
 * }
 * </pre>
 */
@Endpoint(id = "tls")
public class TlsCertificateEndpoint {

    private final TlsCertificateMonitor monitor;

    public TlsCertificateEndpoint(TlsCertificateMonitor monitor) {
        this.monitor = monitor;
    }

    @ReadOperation
    public Map<String, Object> tls() {
        TlsCertificateMonitor.CertificateReport report = monitor.report();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("certificatePath", report.certificatePath());
        body.put("subject", report.subject());
        body.put("notAfter", report.notAfter() == null ? null : report.notAfter().toString());
        body.put("status", report.status());
        body.put("remainingDays", report.remainingDays());
        return body;
    }
}
