package com.tjxt.tjgateway.Filter;

import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjcommon.Model.Response.R;
import com.tjxt.tjcommon.Utils.RoleUtils;
import com.tjxt.tjgateway.Auth.DpopFilter;
import com.tjxt.tjgateway.Auth.WebSessionVerifier;
import com.tjxt.tjgateway.Auth.JwtTokenVerifier;
import com.tjxt.tjgateway.Config.ExcludePathMatcher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NullMarked;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.util.List;

import static com.tjxt.tjgateway.Auth.DpopFilter.getString;

/**
 * 网关 JWT 认证过滤器（对应原项目 AccountAuthFilter 的“解析 token + 传递用户信息”职责）。
 * 职责：
 *   1. 从 authorization 请求头取出 token 并验签（支持裸 token 与 "Bearer xxx" 两种写法）
 *   2. 验签通过：把 LoginUserDTO 作为 principal、角色名作为权限写入 SecurityContext（响应式上下文）
 *   3. 验签失败：白名单路径直接放行（避免前端残留过期 token 导致无法登录），其余交给 401 入口
 * 说明：
 *   - 由 GatewaySecurityConfig 注册到 SecurityWebFilterChain 的认证阶段（AuthorizationWebFilter 之前）
 *   - 该过滤器不是 Spring Bean：避免被 Spring Boot 当作全局 WebFilter 重复注册（导致重复验签）
 *   - 下游服务的用户信息头由 UserInfoRelayFilter 统一注入
 */
@Slf4j
@RequiredArgsConstructor
public class JwtAuthenticationFilter implements WebFilter {

    /** 验签结果在 exchange 上的属性名：供 JsonAuthenticationEntryPoint 输出精确业务码 */
    public static final String AUTH_RESULT_ATTRIBUTE = JwtAuthenticationFilter.class.getName() + ".AUTH_RESULT";

    private final JwtTokenVerifier jwtTokenVerifier;
    private final WebSessionVerifier webSessionVerifier;
    private final ServerAuthenticationEntryPoint authenticationEntryPoint;
    private final ExcludePathMatcher excludePathMatcher;

    /**
     * 鉴权入口：无 token 交给授权规则，有 token 校验会话与 DPoP 绑定。
     */
    @Override
    @NullMarked
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String token = resolveToken(exchange.getRequest());
        if (!StringUtils.hasText(token)) {
            // 未携带 token：按匿名处理，是否放行由授权规则（白名单）决定
            return chain.filter(exchange);
        }

        R<LoginUserDTO> result = jwtTokenVerifier.verify(token);
        if (!result.success()) {
            return rejectAuthentication(exchange, chain, result);
        }

        LoginUserDTO user = result.getData();
        if (!user.isDelegated()) {
            return webSessionVerifier.isActive(user)
                    .flatMap(active -> {
                        if (!active) {
                            return rejectAuthentication(exchange, chain,
                                    R.error(com.tjxt.tjcommon.Constants.ErrorInfo.Code.INVALID_TOKEN,
                                            "会话已失效，请重新登录"));
                        }
                        return authenticate(exchange, chain, token, user);
                    });
        }
        return authenticate(exchange, chain, token, user);
    }

    /**
     * 校验 DPoP 绑定后写入 Reactive SecurityContext，再放行后续链路。
     */
    private Mono<Void> authenticate(ServerWebExchange exchange,
                                    WebFilterChain chain,
                                    String token,
                                    LoginUserDTO user) {
        // DPoP：全局生效后，所有携带 access token 的请求在到达这里之前都已通过 DpopFilter
        // 并写入 DPOP_JKT_ATTRIBUTE；这里再做一次双保险校验，防止过滤器顺序被误调或漏校验。
        String proofJkt = (String) exchange.getAttributes().get(DpopFilter.DPOP_JKT_ATTRIBUTE);
        if (!StringUtils.hasText(proofJkt) || !proofJkt.equals(user.getDpopJkt())) {
            log.warn("令牌与 DPoP 证明不匹配：userId={}, path={}, hasProofJkt={}",
                    user.getUserId(), exchange.getRequest().getPath().value(), StringUtils.hasText(proofJkt));
            return rejectAuthentication(exchange, chain,
                    R.error(ErrorInfo.Code.INVALID_TOKEN, "令牌与 DPoP 证明不匹配"));
        }
        List<GrantedAuthority> authorities = RoleUtils.resolve(user).stream()
                .map(role -> (GrantedAuthority) new SimpleGrantedAuthority(role))
                .toList();
        var authentication = new UsernamePasswordAuthenticationToken(user, token, authorities);
        if (log.isDebugEnabled()) {
            log.debug("网关认证通过：userId={}, roleId={}, roles={}",
                    user.getUserId(), user.getRoleId(), authorities);
        }
        return chain.filter(exchange)
                .contextWrite(ReactiveSecurityContextHolder.withAuthentication(authentication));
    }

    /**
     * token 无效：白名单路径直接放行，其余写认证结果并交给入口点返回 401。
     */
    private Mono<Void> rejectAuthentication(ServerWebExchange exchange,
                                            WebFilterChain chain,
                                            R<LoginUserDTO> result) {
        if (excludePathMatcher.matches(exchange.getRequest().getMethod(),
                exchange.getRequest().getPath().value())) {
            log.debug("白名单路径忽略无效 token：{} {}", exchange.getRequest().getMethod(),
                    exchange.getRequest().getPath().value());
            return chain.filter(exchange);
        }
        exchange.getAttributes().put(AUTH_RESULT_ATTRIBUTE, result);
        return authenticationEntryPoint.commence(exchange,
                new BadCredentialsException(result.getMsg()));
    }

    /**
     * 从请求头解析 token：兼容 "Bearer xxx" 与裸 token。
     */
    private String resolveToken(ServerHttpRequest request) {
        return getString(request);
    }
}
