package com.tjxt.tjgateway.Auth;

import com.auth0.jwt.JWT;
import com.auth0.jwt.exceptions.JWTDecodeException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.tjxt.tjcommon.Constants.AuthConstants;
import com.tjxt.tjcommon.Utils.DpopUtils;
import com.tjxt.tjgateway.Config.SignProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * DPoP（RFC 9449）证明校验过滤器，全局生效，不依赖开关或路径白名单。
 *
 * <p>携带 {@code Authorization} 访问令牌的请求必须带 {@code DPoP} proof：校验签名、htm/htu/iat/ath，
 * 要求 proof 的 jkt 与令牌 {@code cnf.jkt} 一致，并用 Redis SETNX 对 jti 防重放；通过后把 jkt
 * 写入 exchange，供 {@link com.tjxt.tjgateway.Filter.JwtAuthenticationFilter} 复核。</p>
 *
 * <p>未携带令牌的请求放行给后续 Security 链：受保护路由仍会被 401 拦截，公开白名单匿名放行。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DpopFilter implements WebFilter, Ordered {

    /** 校验通过的 proof 的 jkt：JwtAuthenticationFilter 用它核对令牌里的 cnf.jkt */
    public static final String DPOP_JKT_ATTRIBUTE = DpopFilter.class.getName() + ".JKT";

    /** jti 防重放的 Redis key 前缀；完整 key = {@code dpop:jti:{jkt}:{jti}} */
    private static final String JTI_KEY_PREFIX = "dpop:jti:";

    /** access token 的 cnf 声明里承载客户端公钥指纹的字段名 */
    private static final String CNF_JKT = "jkt";

    /** 校验链：顺序敏感——先做低成本比对，最后才解码令牌 */
    private static final List<Function<ProofContext, @Nullable String>> CHECKS = List.of(
            DpopFilter::checkMethod,
            DpopFilter::checkPath,
            DpopFilter::checkIssuedAt,
            DpopFilter::checkTokenHash,
            DpopFilter::checkTokenBinding);

    /** jti 的最小 TTL（秒）：见 {@link #jtiTtl} 的说明，0/负数在 Redis 侧分别是"立即过期"与"报错" */
    private static final long MIN_JTI_TTL_SECONDS = 1L;

    private final SignProperties signProperties;
    private final ReactiveStringRedisTemplate redisTemplate;

    /**
     * 带 access token 的请求必须携带 proof 并通过校验；OPTIONS 与无 token 请求放行。
     */
    @Override
    @NullMarked
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // CORS 预检不带自定义头，直接放行
        if (request.getMethod() == HttpMethod.OPTIONS) {
            return chain.filter(exchange);
        }

        // 未携带访问令牌的请求交给后续 Security 链处理
        String accessToken = resolveToken(request);
        if (!StringUtils.hasText(accessToken)) {
            return chain.filter(exchange);
        }

        // 有令牌但没有 proof：直接拒绝，防止降级绕过
        String proofJwt = request.getHeaders().getFirst(AuthConstants.DPOP_HEADER);
        if (!StringUtils.hasText(proofJwt)) {
            return reject(exchange, "缺少 DPoP 证明");
        }

        // 先验签再解释声明
        DpopUtils.Proof proof;
        try {
            proof = DpopUtils.parseAndVerify(proofJwt);
        } catch (DpopUtils.DpopException e) {
            log.warn("DPoP 证明校验失败：reason={}, path={}, msg={}",
                    e.getReason(), request.getPath().value(), e.getMessage());
            return reject(exchange, "DPoP 证明校验失败");
        }

        // 逐项校验：第一个失败原因即终止，顺序见 CHECKS（先低成本比对，最后才解码令牌）
        long now = System.currentTimeMillis() / 1000;
        var context = new ProofContext(request, accessToken, proof, now,
                signProperties.getTimestampWindowSeconds());
        Optional<String> failure = CHECKS.stream()
                .map(check -> check.apply(context))
                .filter(Objects::nonNull)
                .findFirst();
        if (failure.isPresent()) {
            return reject(exchange, failure.get());
        }

        // jti 防重放
        String jtiKey = JTI_KEY_PREFIX + proof.jkt() + ":" + proof.jti();
        Duration ttl = jtiTtl(now, proof.iat(), signProperties.getTimestampWindowSeconds());
        return redisTemplate.opsForValue().setIfAbsent(jtiKey, "1", ttl)
                .defaultIfEmpty(Boolean.FALSE)
                .flatMap(firstTime -> {
                    if (!Boolean.TRUE.equals(firstTime)) {
                        log.warn("DPoP 重放被拒：jkt={}, jti={}", proof.jkt(), proof.jti());
                        return reject(exchange, "请求已被使用过（jti 重复）");
                    }
                    exchange.getAttributes().put(DPOP_JKT_ATTRIBUTE, proof.jkt());
                    return chain.filter(exchange);
                });
    }

    /**
     * 校验上下文：一次请求的原始请求、令牌、proof 与时间窗。
     */
    private record ProofContext(ServerHttpRequest request, String accessToken,
                                DpopUtils.Proof proof, long now, long windowSeconds) {
    }

    /** 请求方法必须与 proof 的 htm 一致。 */
    @Nullable
    private static String checkMethod(ProofContext context) {
        if (!context.request().getMethod().name().equals(context.proof().htm())) {
            return "DPoP 证明与请求方法不匹配";
        }
        return null;
    }

    /** 请求路径必须与 proof 的 htu 一致（支持完整 URL 形式）。 */
    @Nullable
    private static String checkPath(ProofContext context) {
        if (!context.request().getPath().value().equals(normalizeHtu(context.proof().htu()))) {
            return "DPoP 证明与请求路径不匹配";
        }
        return null;
    }

    /** proof 的 iat 必须落在允许的时间窗内。 */
    @Nullable
    private static String checkIssuedAt(ProofContext context) {
        if (Math.abs(context.now() - context.proof().iat()) > context.windowSeconds()) {
            return "请求时间与服务器偏差过大，请检查设备时间";
        }
        return null;
    }

    /** ath 必须绑定当前访问令牌。 */
    @Nullable
    private static String checkTokenHash(ProofContext context) {
        if (!StringUtils.hasText(context.proof().ath())
                || !context.proof().ath().equals(DpopUtils.ath(context.accessToken()))) {
            return "DPoP 证明与访问令牌不匹配";
        }
        return null;
    }

    /**
     * 令牌必须是 access 类型，且其 cnf.jkt 与 proof 的 jkt 一致。
     * <p>此处只解码，验签在 {@code JwtAuthenticationFilter}。</p>
     */
    @Nullable
    private static String checkTokenBinding(ProofContext context) {
        DecodedJWT decoded;
        try {
            decoded = JWT.decode(context.accessToken());
        } catch (JWTDecodeException e) {
            return "访问令牌无效";
        }
        String tokenType = decoded.getClaim(AuthConstants.CLAIM_TOKEN_TYPE).asString();
        if (!AuthConstants.TOKEN_TYPE_ACCESS.equals(tokenType)) {
            return "访问令牌无效";
        }
        if (!context.proof().jkt().equals(readCnfJkt(decoded))) {
            log.warn("DPoP 证明与令牌 cnf.jkt 不匹配：path={}", context.request().getPath().value());
            return "令牌与 DPoP 证明不匹配";
        }
        return null;
    }

    /**
     * 读取 access token 的 {@code cnf.jkt}；缺失/格式异常返回 null（不报错）。
     */
    private static String readCnfJkt(DecodedJWT jwt) {
        try {
            Map<String, Object> cnf = jwt.getClaim(AuthConstants.CLAIM_CNF).asMap();
            if (cnf == null) {
                return null;
            }
            Object jkt = cnf.get(CNF_JKT);
            return jkt instanceof String value && StringUtils.hasText(value) ? value : null;
        } catch (Exception e) {
            log.debug("访问令牌 cnf 声明格式非法：{}", e.getMessage());
            return null;
        }
    }

    /**
     * 规整 htu：前端平时发浏览器可见路径（{@code /course/v2/courses/1}），也允许发完整 URL。
     * <p>带 scheme/host 时取 URI 的 raw path —— 与 {@code request.getPath().value()} 一样保留
     * 百分号编码，避免解码后与网关路径不相等。</p>
     */
    private static String normalizeHtu(String htu) {
        if (!StringUtils.hasText(htu)) {
            return null;
        }
        try {
            URI uri = URI.create(htu);
            if (uri.getScheme() != null || uri.getHost() != null) {
                return uri.getRawPath();
            }
        } catch (IllegalArgumentException e) {
            log.debug("DPoP htu 不是合法 URI：{}", htu);
        }
        return htu;
    }

    /**
     * 从 Authorization 头解析 access token：兼容 "Bearer xxx" 与裸 token。
     */
    private String resolveToken(ServerHttpRequest request) {
        return getString(request);
    }

    /**
     * 从 Authorization 头取 token，兼容 "Bearer xxx" 与裸 token；没有则返回 null。
     */
    @Nullable
    public static String getString(ServerHttpRequest request) {
        String header = request.getHeaders().getFirst(AuthConstants.AUTHORIZATION_HEADER);
        if (!StringUtils.hasText(header)) {
            return null;
        }
        String token = header.trim();
        if (token.regionMatches(true, 0, AuthConstants.BEARER_PREFIX, 0, AuthConstants.BEARER_PREFIX.length())) {
            token = token.substring(AuthConstants.BEARER_PREFIX.length()).trim();
        }
        return StringUtils.hasText(token) ? token : null;
    }

    /**
     * jti 存活至 proof 签发时间（iat）加允许时间窗，覆盖客户端时钟超前的情况。
     * <p>语义与旧签名实现的 nonceTtl 一致：TTL 最小 1 秒，避免边界请求使用零过期时间。
     */
    static Duration jtiTtl(long now, long iat, long windowSeconds) {
        long ttlSeconds = iat + windowSeconds - now;
        return Duration.ofSeconds(Math.max(ttlSeconds, MIN_JTI_TTL_SECONDS));
    }

    /** 返回 401 JSON 并终止请求。 */
    private Mono<Void> reject(ServerWebExchange exchange, String message) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().add("Content-Type", "application/json;charset=UTF-8");
        byte[] bytes = ("{\"code\":401,\"msg\":\"" + message + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    /**
     * 过滤器顺序：在 RequestIdRelayFilter 之后、JwtAuthenticationFilter 之前。
     */
    @Override
    public int getOrder() {
        // 必须在 RequestIdRelayFilter（HIGHEST_PRECEDENCE）之后、JwtAuthenticationFilter 之前：
        // 先有 requestId 便于日志关联，再校验 DPoP，最后才做 token 鉴权。
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
