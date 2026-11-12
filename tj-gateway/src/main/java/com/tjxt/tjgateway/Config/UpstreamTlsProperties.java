package com.tjxt.tjgateway.Config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 网关到业务服务的 mTLS 配置。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "gw.upstream-tls")
public class UpstreamTlsProperties {

    private boolean enabled = false;
    private String ca;
    private String clientCertificate;
    private String clientKey;
}
