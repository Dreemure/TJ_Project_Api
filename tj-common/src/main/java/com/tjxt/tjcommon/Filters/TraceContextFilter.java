package com.tjxt.tjcommon.Filters;

import com.tjxt.tjcommon.Utils.TraceContext;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID_HEADER;

/**
 * 链路追踪过滤器。
 * 职责：读 X-Request-Id → 校验（不合法则生成 16 位 hex）→ 写 MDC → 回写响应头 → finally 清理。
 * 说明：
 *   - 只有合法值才沿用，避免外部伪造或用换行符污染日志；
 *   - 老口径 requestId 头作为兜底：内部调用只带 requestId 时链路不断；
 *   - 与 {@link RequestIdFilter} 并存，本过滤器排在它前面；只清 traceId，不动 requestId。
 */
public class TraceContextFilter implements Filter {

    @Override
    public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        if (!(request instanceof HttpServletRequest httpRequest) || !(response instanceof HttpServletResponse httpResponse)) {
            chain.doFilter(request, response);
            return;
        }
        String traceId = TraceContext.resolve(firstValid(
                httpRequest.getHeader(TRACE_ID_HEADER),
                httpRequest.getHeader(REQUEST_ID_HEADER)));
        TraceContext.set(traceId);
        httpResponse.setHeader(TRACE_ID_HEADER, traceId);
        try {
            chain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }

    /** 优先用 X-Request-Id，非法时才回落到老口径 requestId 头 */
    private static String firstValid(String primary, String fallback) {
        return TraceContext.isValid(primary) ? primary : fallback;
    }
}
