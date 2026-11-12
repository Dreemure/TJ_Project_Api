package com.tjxt.tjgateway.Filter;

import com.tjxt.tjgateway.Config.SecurityHeadersProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class SecurityHeadersWebFilterTest {

    @Test
    @DisplayName("网关响应包含 CSP、HSTS 与常用安全头")
    void addsSecurityHeaders() {
        SecurityHeadersProperties properties = new SecurityHeadersProperties();
        SecurityHeadersWebFilter filter = new SecurityHeadersWebFilter(properties);
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/search/v2/search/trending").build());
        // 安全头在响应提交前写入，测试链必须完成响应才能触发 beforeCommit。
        WebFilterChain chain = currentExchange -> currentExchange.getResponse().setComplete();

        filter.filter(exchange, chain).block();

        assertEquals("nosniff", exchange.getResponse().getHeaders().getFirst("X-Content-Type-Options"));
        assertEquals("DENY", exchange.getResponse().getHeaders().getFirst("X-Frame-Options"));
        assertEquals("no-referrer", exchange.getResponse().getHeaders().getFirst("Referrer-Policy"));
        assertNotNull(exchange.getResponse().getHeaders().getFirst("Content-Security-Policy"));
        assertNotNull(exchange.getResponse().getHeaders().getFirst("Strict-Transport-Security"));
    }
}
