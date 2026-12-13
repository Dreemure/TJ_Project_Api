package com.tjxt.tjgateway.Filter;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;

import java.util.concurrent.atomic.AtomicReference;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID_HEADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class RequestIdRelayFilterTest {

    private static final String CLIENT_FORGED_ID = "forged-client-trace-id";

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("网关生成 traceId：同时写 MDC 与 X-Request-Id 头，请求结束清理")
    void relaysTraceIdToDownstreamAndMdc() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/user/v2/users").build());
        AtomicReference<String> downstreamTraceId = new AtomicReference<>();
        AtomicReference<String> mdcTraceId = new AtomicReference<>();
        AtomicReference<String> mdcRequestId = new AtomicReference<>();

        WebFilterChain chain = current -> {
            downstreamTraceId.set(current.getRequest().getHeaders().getFirst(TRACE_ID_HEADER));
            mdcTraceId.set(MDC.get(TRACE_ID));
            mdcRequestId.set(MDC.get(REQUEST_ID_HEADER));
            return current.getResponse().setComplete();
        };

        new RequestIdRelayFilter().filter(exchange, chain).block();

        String traceId = downstreamTraceId.get();
        assertNotNull(traceId, "下游必须收到 X-Request-Id");
        assertEquals(32, traceId.length(), "网关仍用 32 位 uuid（去横线）");
        assertEquals(traceId, mdcTraceId.get());
        assertEquals(traceId, mdcRequestId.get(), "两个 MDC key 同值，日志过渡期不出现两套编号");

        assertNull(MDC.get(TRACE_ID), "请求结束后清理 traceId");
        assertNull(MDC.get(REQUEST_ID_HEADER));
    }

    @Test
    @DisplayName("客户端自带的 X-Request-Id 不沿用，避免伪造链路")
    void ignoresClientProvidedTraceId() {
        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/user/v2/users").header(TRACE_ID_HEADER, CLIENT_FORGED_ID).build());
        AtomicReference<String> downstreamTraceId = new AtomicReference<>();

        WebFilterChain chain = current -> {
            downstreamTraceId.set(current.getRequest().getHeaders().getFirst(TRACE_ID_HEADER));
            return current.getResponse().setComplete();
        };

        new RequestIdRelayFilter().filter(exchange, chain).block();

        assertNotNull(downstreamTraceId.get());
        assertNotEquals(CLIENT_FORGED_ID, downstreamTraceId.get());
    }
}
