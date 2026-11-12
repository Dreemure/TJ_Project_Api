package com.tjxt.tjcommon.Security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import java.io.IOException;
import java.security.cert.X509Certificate;
import java.util.List;

/**
 * Servlet 服务的 mTLS 身份与 CRL 校验过滤器。
 */
public class MtlsCallerVerificationFilter extends OncePerRequestFilter {

    private static final String CERTIFICATE_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";

    private final MtlsSecurityProperties properties;
    private final CertificateRevocationChecker revocationChecker;

    public MtlsCallerVerificationFilter(
            MtlsSecurityProperties properties,
            CertificateRevocationChecker revocationChecker) {
        this.properties = properties;
        this.revocationChecker = revocationChecker;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!properties.isEnabled()) {
            filterChain.doFilter(request, response);
            return;
        }

        X509Certificate certificate = clientCertificate(request);
        if (certificate == null) {
            // Kubernetes/Actuator 探针无法携带客户端证书；健康检查不暴露业务数据，
            // 因此只对该路径保留无证书探测能力。客户端 TLS 使用 want，业务路径仍由本过滤器强制身份。
            if (request.getRequestURI().startsWith("/actuator/")) {
                filterChain.doFilter(request, response);
                return;
            }
            if (properties.isRequireClientCertificate()) {
                reject(response, "缺少客户端证书");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        try {
            if (revocationChecker.isRevoked(certificate)) {
                reject(response, "客户端证书已被吊销");
                return;
            }
        } catch (IllegalStateException e) {
            reject(response, "证书吊销状态不可确认");
            return;
        }

        String callerCn = commonName(certificate);
        List<String> allowed = properties.getHttpAllowedCallers();
        if (callerCn == null || allowed == null || allowed.stream()
                .noneMatch(value -> "*".equals(value) || value.equalsIgnoreCase(callerCn))) {
            reject(response, "调用方证书身份无权访问");
            return;
        }
        filterChain.doFilter(request, response);
    }

    public static String commonName(X509Certificate certificate) {
        try {
            LdapName name = new LdapName(certificate.getSubjectX500Principal().getName());
            for (Rdn rdn : name.getRdns()) {
                if ("CN".equalsIgnoreCase(rdn.getType())) {
                    return String.valueOf(rdn.getValue());
                }
            }
            return null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private X509Certificate clientCertificate(HttpServletRequest request) {
        Object value = request.getAttribute(CERTIFICATE_ATTRIBUTE);
        if (value instanceof X509Certificate[] certificates && certificates.length > 0) {
            return certificates[0];
        }
        return null;
    }

    private void reject(HttpServletResponse response, String reason) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":403,\"msg\":\"" + reason + "\"}");
    }
}
