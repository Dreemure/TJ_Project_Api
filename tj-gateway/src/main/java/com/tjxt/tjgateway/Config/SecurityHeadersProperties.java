package com.tjxt.tjgateway.Config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 浏览器安全响应头配置。
 */
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tj.security.headers")
public class SecurityHeadersProperties {

    private boolean enabled = true;
    private boolean hstsEnabled = true;
    private long hstsMaxAgeSeconds = 31_536_000L;
    private String contentSecurityPolicy =
            "default-src 'self'; img-src 'self' data:; style-src 'self' 'unsafe-inline'; "
                    + "script-src 'self' 'unsafe-inline'; font-src 'self' data:; "
                    + "connect-src 'self'; frame-ancestors 'none'; object-src 'none'; "
                    + "base-uri 'self'; form-action 'self'";
}
