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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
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
import java.util.Map;

/**
 * DPoP（RFC 9449）证明校验过滤器，默认关闭。
 *
 * <p>每次请求校验 {@code DPoP} 头里的 proof JWT：签名（公钥内嵌在 proof 的 jwk 里，
 * 不再有公钥登记表）、htm / htu / iat / ath，并把 proof 的 jkt 与 access token 的
 * {@code cnf.jkt} 绑定；jti 用 Redis SETNX 防重放。通过后把 jkt 写入 exchange 属性，
 * 供 {@link com.tjxt.tjgateway.Filter.JwtAuthenticationFilter} 在 token 验签后复核。</p>
 *
 * <p>只校验请求方法与路径，不读取请求体；报文完整性依赖 TLS。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "tj.sign.enabled", havingValue = "true")
public class DpopFilter implements WebFilter, Ordered {

    /** 校验通过的 proof 的 jkt：JwtAuthenticationFilter 用它核对令牌里的 cnf.jkt */
    public static final String DPOP_JKT_ATTRIBUTE = DpopFilter.class.getName() + ".JKT";

    /** jti 防重放的 Redis key 前缀；完整 key = {@code dpop:jti:{jkt}:{jti}} */
    private static final String JTI_KEY_PREFIX = "dpop:jti:";

    /** access token 的 cnf 声明里承载客户端公钥指纹的字段名 */
    private static final String CNF_JKT = "jkt";

    /** jti 的最小 TTL（秒）：见 {@link #jtiTtl} 的说明，0/负数在 Redis 侧分别是"立即过期"与"报错" */
    private static final long MIN_JTI_TTL_SECONDS = 1L;

    private final SignProperties signProperties;
    private final ReactiveStringRedisTemplate redisTemplate;

    @Override
    @NullMarked
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // 1. 是否需要对这条请求校验（路径匹配 + 方法过滤；OPTIONS / 排除路径放行）
        if (!signProperties.shouldVerify(request.getPath().value(), request.getMethod())) {
            return chain.filter(exchange);
        }

        // 2. 先做便宜检查：两个凭据缺任一都直接拒绝。
        //    不能"没带 proof 就当没启用签名放行"，否则 DPoP 可被"不发头"绕过。
        String proofJwt = request.getHeaders().getFirst(AuthConstants.DPOP_HEADER);
        String accessToken = resolveToken(request);
        if (!StringUtils.hasText(proofJwt) || !StringUtils.hasText(accessToken)) {
            return reject(exchange, "缺少 DPoP 证明/访问令牌");
        }

        // 3. 解析 proof 并验签（最贵的一步，放在结构与声明检查之前之前先做，
        //    避免未验签的声明被用于任何判断）
        DpopUtils.Proof proof;
        try {
            proof = DpopUtils.parseAndVerify(proofJwt);
        } catch (DpopUtils.DpopException e) {
            log.warn("DPoP 证明校验失败：reason={}, path={}, msg={}",
                    e.getReason(), request.getPath().value(), e.getMessage());
            return reject(exchange, "DPoP 证明校验失败");
        }

        // 4. 请求语义：方法与路径必须与 proof 声明严格一致
        if (!request.getMethod().name().equals(proof.htm())) {
            return reject(exchange, "DPoP 证明与请求方法不匹配");
        }
        if (!request.getPath().value().equals(normalizeHtu(proof.htu()))) {
            return reject(exchange, "DPoP 证明与请求路径不匹配");
        }

        // 5. 时间窗：与旧签名实现一致，允许客户端时钟两侧各偏差一个窗口
        long now = System.currentTimeMillis() / 1000;
        if (Math.abs(now - proof.iat()) > signProperties.getTimestampWindowSeconds()) {
            return reject(exchange, "请求时间与服务器偏差过大，请检查设备时间");
        }

        // 6. ath = Base64url(SHA-256(access token))，证明"这个 proof 是给这个令牌签的"
        if (!StringUtils.hasText(proof.ath()) || !proof.ath().equals(DpopUtils.ath(accessToken))) {
            return reject(exchange, "DPoP 证明与访问令牌不匹配");
        }

        // 7. 令牌里的 cnf.jkt 必须等于 proof 的 jkt：证明客户端同时持有令牌与私钥。
        //    JWT.decode 只解码不验签 —— 验签由后面的 JwtAuthenticationFilter 负责；
        //    这里先做一致性检查，避免把无效令牌放行到更贵的验签/会话查询阶段。
        DecodedJWT decoded;
        try {
            decoded = JWT.decode(accessToken);
        } catch (JWTDecodeException e) {
            return reject(exchange, "访问令牌无效");
        }
        String tokenType = decoded.getClaim(AuthConstants.CLAIM_TOKEN_TYPE).asString();
        if (!AuthConstants.TOKEN_TYPE_ACCESS.equals(tokenType)) {
            return reject(exchange, "访问令牌无效");
        }
        if (!proof.jkt().equals(readCnfJkt(decoded))) {
            log.warn("DPoP 证明与令牌 cnf.jkt 不匹配：path={}", request.getPath().value());
            return reject(exchange, "令牌与 DPoP 证明不匹配");
        }

        // 8. 防重放：同一个 (jkt, jti) 在时间窗内只能成功一次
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
     * 读取 access token 的 {@code cnf.jkt}；缺失/格式异常返回 null（不报错）。
     */
    private String readCnfJkt(DecodedJWT jwt) {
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
    private String normalizeHtu(String htu) {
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

    private Mono<Void> reject(ServerWebExchange exchange, String message) {
        exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
        exchange.getResponse().getHeaders().add("Content-Type", "application/json;charset=UTF-8");
        byte[] bytes = ("{\"code\":401,\"msg\":\"" + message + "\"}")
                .getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        // 必须在 RequestIdRelayFilter（HIGHEST_PRECEDENCE）之后、JwtAuthenticationFilter 之前：
        // 先有 requestId 便于日志关联，再校验 DPoP，最后才做 token 鉴权。
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }
}
