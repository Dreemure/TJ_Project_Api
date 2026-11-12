package com.tjxt.tjcommon.Security;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.security.auth.x500.X500Principal;
import java.security.cert.X509Certificate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MtlsCallerVerificationFilterTest {

    private MtlsSecurityProperties properties;
    private CertificateRevocationChecker revocationChecker;
    private MtlsCallerVerificationFilter filter;

    @BeforeEach
    void setUp() {
        properties = new MtlsSecurityProperties();
        properties.setEnabled(true);
        properties.setRequireClientCertificate(true);
        revocationChecker = mock(CertificateRevocationChecker.class);
        filter = new MtlsCallerVerificationFilter(properties, revocationChecker);
    }

    @Test
    @DisplayName("业务请求缺少客户端证书时返回 403")
    void rejectsBusinessRequestWithoutCertificate() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v2/users/1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertEquals(403, response.getStatus());
    }

    @Test
    @DisplayName("Actuator 探针允许不带客户端证书")
    void permitsActuatorProbeWithoutCertificate() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/health");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("只允许证书 CN 为 gateway-service 的 HTTP 调用方")
    void authorizesOnlyConfiguredCallerCn() throws Exception {
        MockHttpServletRequest allowedRequest = new MockHttpServletRequest("GET", "/v2/users/1");
        allowedRequest.setAttribute("jakarta.servlet.request.X509Certificate",
                new X509Certificate[]{certificate("gateway-service")});
        MockHttpServletResponse allowedResponse = new MockHttpServletResponse();
        filter.doFilter(allowedRequest, allowedResponse, new MockFilterChain());
        assertEquals(200, allowedResponse.getStatus());

        MockHttpServletRequest deniedRequest = new MockHttpServletRequest("GET", "/v2/users/1");
        deniedRequest.setAttribute("jakarta.servlet.request.X509Certificate",
                new X509Certificate[]{certificate("remark-service")});
        MockHttpServletResponse deniedResponse = new MockHttpServletResponse();
        filter.doFilter(deniedRequest, deniedResponse, new MockFilterChain());
        assertEquals(403, deniedResponse.getStatus());
    }

    private static X509Certificate certificate(String commonName) {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getSubjectX500Principal())
                .thenReturn(new X500Principal("CN=" + commonName + ",O=TJ_Project_Api"));
        return certificate;
    }
}
