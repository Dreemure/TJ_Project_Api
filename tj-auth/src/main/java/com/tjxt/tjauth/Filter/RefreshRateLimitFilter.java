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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

/**
 * 刷新端点限流：POST /v2/accounts/refresh 与 /v2/accounts/admin/refresh，
 * 按 IP 与 refresh Cookie 双维度固定窗口计数。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class RefreshRateLimitFilter extends OncePerRequestFilter {

    private static final String IP_PREFIX = "tj:auth:rl:refresh:ip:";
    private static final String COOKIE_PREFIX = "tj:auth:rl:refresh:cookie:";
    private static final String[] REFRESH_PATHS = {"/v2/accounts/refresh", "/v2/accounts/admin/refresh"};
    private static final String[] COOKIE_NAMES = {"refresh", "admin-refresh"};

    private final AuthProperties authProperties;
    private final RefreshRateLimiter rateLimiter;

    /**
     * 只拦截两个刷新端点的 POST；限流关闭或方法不符时直接放行。
     */
    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        var limit = authProperties.getRefreshLimit();
        if (!limit.isEnabled() || !"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        for (String path : REFRESH_PATHS) {
            if (uri.endsWith(path)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 按规则逐条判断，任一维度超限即返回 429（审计记录实际生效的阈值）。
     */
    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        var limit = authProperties.getRefreshLimit();
        String clientIp = clientIp(request);
        List<RateRule> rules = new ArrayList<>(2);
        rules.add(new RateRule("ip", IP_PREFIX + clientIp, limit.getIpLimit(), limit.getWindowSeconds()));
        String cookieKey = cookieKey(request);
        if (cookieKey != null) {
            rules.add(new RateRule("cookie", cookieKey, limit.getCookieLimit(), limit.getWindowSeconds()));
        }
        Optional<RateRule> exceeded = rules.stream()
                .filter(rule -> !rateLimiter.allow(rule.key(), rule.limit(), rule.windowSeconds()))
                .findFirst();
        if (exceeded.isPresent()) {
            RateRule rule = exceeded.get();
            SecurityAudit.rateLimited("refresh", clientIp, rule.limit(), clientIp, request.getHeader("User-Agent"));
            writeTooManyRequests(response, rule.windowSeconds());
            return;
        }
        filterChain.doFilter(request, response);
    }

    /**
     * 取刷新 Cookie 的计数键：按键值哈希，避免令牌原文进入 Redis 键名。
     */
    private String cookieKey(HttpServletRequest request) {
        var cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (var cookie : cookies) {
            for (String name : COOKIE_NAMES) {
                if (name.equals(cookie.getName())
                        && cookie.getValue() != null && !cookie.getValue().isEmpty()) {
                    return COOKIE_PREFIX + hash(cookie.getValue());
                }
            }
        }
        return null;
    }

    /**
     * 取客户端 IP：优先网关注入的 x-client-ip，其次 X-Forwarded-For 首段，最后 remoteAddr。
     * <p>直连 auth 时 XFF 可被客户端伪造，IP 维度只作粗粒度限流，主要约束是 Cookie 维度。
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
     * 取 SHA-256 前 8 字节十六进制，作为计数键后缀。
     */
    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }

    /**
     * 写出 429：Retry-After 给出重试窗口，响应体沿用统一 R 结构。
     */
    private void writeTooManyRequests(HttpServletResponse response, long windowSeconds) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(windowSeconds));
        response.setHeader("Cache-Control", "no-store");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(JSON.toJSONString(R.error(429, "请求过于频繁，请稍后重试")));
    }
}
