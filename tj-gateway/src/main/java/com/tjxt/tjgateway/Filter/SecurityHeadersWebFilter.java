package com.tjxt.tjgateway.Filter;

import com.tjxt.tjgateway.Config.SecurityHeadersProperties;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

/**
 * 为网关的所有响应统一补充浏览器安全头。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersWebFilter implements WebFilter {

    private final SecurityHeadersProperties properties;

    /**
     * 初始化安全响应头网页过滤器所需的依赖与配置。
     *
     * @param properties 可绑定的组件配置
     */
    public SecurityHeadersWebFilter(SecurityHeadersProperties properties) {
        this.properties = properties;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        if (!properties.isEnabled()) {
            return chain.filter(exchange);
        }
        exchange.getResponse().beforeCommit(() -> {
            HttpHeaders headers = exchange.getResponse().getHeaders();
            headers.set("X-Content-Type-Options", "nosniff");
            headers.set("X-Frame-Options", "DENY");
            headers.set("Referrer-Policy", "no-referrer");
            headers.set("Permissions-Policy",
                    "camera=(), microphone=(), geolocation=(), payment=(), usb=()");
            headers.set("Cross-Origin-Opener-Policy", "same-origin");
            headers.set("Cross-Origin-Resource-Policy", "same-site");
            headers.set("X-XSS-Protection", "0");
            headers.set("Content-Security-Policy", properties.getContentSecurityPolicy());
            if (properties.isHstsEnabled()) {
                headers.set("Strict-Transport-Security",
                        "max-age=" + properties.getHstsMaxAgeSeconds()
                                + "; includeSubDomains; preload");
            }
            return Mono.empty();
        });
        return chain.filter(exchange);
    }
}
