package com.tjxt.tjauth.Filter;

import com.alibaba.fastjson2.JSON;
import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Service.RateRule;
import com.tjxt.tjauth.Service.RefreshRateLimiter;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Response.R;
import com.tjxt.tjcommon.Security.SecurityAudit;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * 登录端点限流：POST /v2/accounts/login 与 /v2/accounts/admin/login，按 IP 固定窗口计数。
 * <p>这是第一层粗限流；同账号的失败锁定在 {@link com.tjxt.tjauth.Service.LoginAttemptGuard}。</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 9)
@RequiredArgsConstructor
public class LoginRateLimitFilter extends OncePerRequestFilter {

    private static final String IP_PREFIX = "tj:auth:rl:login:ip:";
    private static final String[] LOGIN_PATHS = {"/v2/accounts/login", "/v2/accounts/admin/login"};

    private final AuthProperties authProperties;
    private final RefreshRateLimiter rateLimiter;

    /**
     * 只拦截两个登录端点的 POST；限流关闭或方法不符时直接放行。
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        var limit = authProperties.getLoginLimit();
        if (!limit.isEnabled() || !"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        for (String path : LOGIN_PATHS) {
            if (uri.endsWith(path)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 规则任一超限即返回 429，否则继续过滤器链。
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        var limit = authProperties.getLoginLimit();
        String clientIp = clientIp(request);
        List<RateRule> rules = List.of(new RateRule("ip", IP_PREFIX + clientIp,
                limit.getIpLimit(), limit.getWindowSeconds()));
        Optional<RateRule> exceeded = rules.stream()
                .filter(rule -> !rateLimiter.allow(rule.key(), rule.limit(), rule.windowSeconds()))
                .findFirst();
        if (exceeded.isPresent()) {
            RateRule rule = exceeded.get();
            SecurityAudit.rateLimited("login", clientIp, rule.limit(), clientIp, request.getHeader("User-Agent"));
            writeTooManyRequests(response, rule.windowSeconds());
            return;
        }
        filterChain.doFilter(request, response);
    }

    /**
     * 取客户端 IP：优先网关注入的 x-client-ip，其次 X-Forwarded-For 首段，最后 remoteAddr。
     * <p>直连 auth 时 XFF 可被客户端伪造，只作粗粒度限流。
     */
    private String clientIp(HttpServletRequest request) {
        String clientIp = request.getHeader(AuthConstants.CLIENT_IP_HEADER);
        if (clientIp != null && !clientIp.isBlank()) {
            return clientIp.trim();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * 写出 429：Retry-After 给出重试窗口，响应体沿用统一 R 结构。
     */
    private void writeTooManyRequests(HttpServletResponse response, long windowSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(windowSeconds));
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSON.toJSONString(R.error(429, "登录尝试过于频繁，请稍后重试")));
    }
}
