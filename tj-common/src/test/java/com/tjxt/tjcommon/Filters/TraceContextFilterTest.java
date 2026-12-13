package com.tjxt.tjcommon.Filters;

import com.tjxt.tjcommon.Utils.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID_HEADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * TraceContextFilter 单测：沿用 / 生成 / 清理。
 */
class TraceContextFilterTest {

    private static final String LEGAL_TRACE_ID = "3f2a9c1d7b8e4a60";
    private static final String LEGACY_REQUEST_ID = "0123456789abcdef0123456789abcdef";

    private final TraceContextFilter filter = new TraceContextFilter();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("合法的 X-Request-Id：沿用原值、写 MDC、回写响应头，结束后清理")
    void reusesValidHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/user/v2/users");
        request.addHeader(TRACE_ID_HEADER, LEGAL_TRACE_ID);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> inChain.set(TraceContext.current()));

        assertEquals(LEGAL_TRACE_ID, inChain.get(), "链路内应能读到 traceId");
        assertEquals(LEGAL_TRACE_ID, response.getHeader(TRACE_ID_HEADER), "响应头应回写 traceId");
        assertNull(TraceContext.current(), "请求结束后必须清理 MDC");
    }

    @Test
    @DisplayName("缺失或非法：生成 16 位 hex，不回传外部非法值")
    void generatesWhenHeaderMissingOrIllegal() throws Exception {
        String[] illegalHeaders = {null, "", "short", "bad value!", "x".repeat(65), "abc\n1234"};
        for (String header : illegalHeaders) {
            MockHttpServletRequest request = new MockHttpServletRequest("GET", "/ping");
            if (header != null) request.addHeader(TRACE_ID_HEADER, header);
            MockHttpServletResponse response = new MockHttpServletResponse();
            AtomicReference<String> inChain = new AtomicReference<>();

            filter.doFilter(request, response, (req, res) -> inChain.set(TraceContext.current()));

            String traceId = inChain.get();
            assertNotNull(traceId, "链路内必须有 traceId: " + header);
            assertTrue(traceId.matches("[0-9a-f]{16}"), "应生成 16 位 hex，实际: " + traceId);
            assertEquals(traceId, response.getHeader(TRACE_ID_HEADER));
            assertNull(TraceContext.current());
        }
    }

    @Test
    @DisplayName("只有老口径 requestId 头时可兜底沿用，保证内部调用链路不断")
    void fallsBackToLegacyRequestIdHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/internal/ping");
        request.addHeader(REQUEST_ID_HEADER, LEGACY_REQUEST_ID);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> inChain = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> inChain.set(TraceContext.current()));

        assertEquals(LEGACY_REQUEST_ID, inChain.get());
        assertEquals(LEGACY_REQUEST_ID, response.getHeader(TRACE_ID_HEADER));
        assertNull(TraceContext.current());
    }

    @Test
    @DisplayName("业务抛异常同样清理，且不动 requestId 等其他 MDC key")
    void clearsTraceIdWhenChainThrows() {
        MDC.put(REQUEST_ID_HEADER, LEGACY_REQUEST_ID);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/boom");
        request.addHeader(TRACE_ID_HEADER, LEGAL_TRACE_ID);
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThrows(IllegalStateException.class, () -> filter.doFilter(request, response, (req, res) -> {
            assertEquals(LEGAL_TRACE_ID, TraceContext.current());
            throw new IllegalStateException("boom");
        }));

        assertNull(TraceContext.current(), "异常路径也要清理 traceId");
        assertEquals(LEGACY_REQUEST_ID, MDC.get(REQUEST_ID_HEADER), "不应误清 requestId");
    }
}
