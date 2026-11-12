package com.tjxt.tjcommon.Security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/**
 * mTLS 应用层身份与吊销检查配置。
 */
@ConfigurationProperties(prefix = "tj.mtls")
public class MtlsSecurityProperties {

    private boolean enabled = false;
    private boolean requireClientCertificate = true;
    private boolean crlEnabled = false;
    private String crlFile;
    private String caCertificate;
    private Duration crlRefreshInterval = Duration.ofMinutes(5);
    private List<String> httpAllowedCallers = List.of("gateway-service");

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isRequireClientCertificate() {
        return requireClientCertificate;
    }

    public void setRequireClientCertificate(boolean requireClientCertificate) {
        this.requireClientCertificate = requireClientCertificate;
    }

    public boolean isCrlEnabled() {
        return crlEnabled;
    }

    public void setCrlEnabled(boolean crlEnabled) {
        this.crlEnabled = crlEnabled;
    }

    public String getCrlFile() {
        return crlFile;
    }

    public void setCrlFile(String crlFile) {
        this.crlFile = crlFile;
    }

    public String getCaCertificate() {
        return caCertificate;
    }

    public void setCaCertificate(String caCertificate) {
        this.caCertificate = caCertificate;
    }

    public Duration getCrlRefreshInterval() {
        return crlRefreshInterval;
    }

    public void setCrlRefreshInterval(Duration crlRefreshInterval) {
        this.crlRefreshInterval = crlRefreshInterval;
    }

    public List<String> getHttpAllowedCallers() {
        return httpAllowedCallers;
    }

    public void setHttpAllowedCallers(List<String> httpAllowedCallers) {
        this.httpAllowedCallers = httpAllowedCallers;
    }
}
