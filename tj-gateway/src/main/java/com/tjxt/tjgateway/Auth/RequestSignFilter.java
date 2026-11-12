package com.tjxt.tjgateway.Auth;

import com.tjxt.tjcommon.Utils.RequestSignUtils;
import com.tjxt.tjgateway.Config.SignProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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

import java.security.PublicKey;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * 按配置路径验证请求签名，默认关闭。
 * <p>只签 METHOD、PATH、QUERY、TIMESTAMP、NONCE，不读取请求体；正文完整性依赖 TLS。
 * <p>协议与适用范围见 docs/request-signing.md。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "tj.sign.enabled", havingValue = "true")
public class RequestSignFilter implements WebFilter, Ordered {

    public static final String HEADER_KEY_ID = "X-Tj-Key-Id";
    public static final String HEADER_TIMESTAMP = "X-Tj-Timestamp";
    public static final String HEADER_NONCE = "X-Tj-Nonce";
    public static final String HEADER_SIGNATURE = "X-Tj-Signature";

    /** nonce 防重放的 Redis key 前缀 */
    private static final String NONCE_KEY_PREFIX = "sign:nonce:";

    private final SignProperties signProperties;
    private final SignKeyResolver signKeyResolver;
    private final ReactiveStringRedisTemplate redisTemplate;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();

        // 1. 是否需要对这条请求验签（路径匹配 + 方法过滤）
        if (!signProperties.shouldVerify(request.getPath().value(), request.getMethod())) {
            return chain.filter(exchange);
        }

        String keyId = header(request, HEADER_KEY_ID);
        String timestamp = header(request, HEADER_TIMESTAMP);
        String nonce = header(request, HEADER_NONCE);
        String signature = header(request, HEADER_SIGNATURE);

        // 2. 四个头缺任一 → 拒绝。缺头说明客户端没按协议来，不能"当没签名放行"，
        //    否则等于签名机制可以被"不发签名头"绕过。
        if (!StringUtils.hasText(keyId) || !StringUtils.hasText(timestamp)
                || !StringUtils.hasText(nonce) || !StringUtils.hasText(signature)) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "缺少请求签名头");
        }

        // 3. 时间戳窗口（便宜检查，先做）
        long ts;
        try {
            ts = Long.parseLong(timestamp);
        } catch (NumberFormatException e) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "签名时间戳格式错误");
        }
        long now = System.currentTimeMillis() / 1000;
        if (Math.abs(now - ts) > signProperties.getTimestampWindowSeconds()) {
            // 明确指出可能是设备时间不准 —— 移动端时钟偏移是这条错误最常见的原因
            return reject(exchange, HttpStatus.UNAUTHORIZED,
                    "请求时间与服务器偏差过大，请检查设备时间");
        }

        // 4. 防重放：nonce 在时间窗内只能用一次。
        //    必须在验签**之前**做 —— 否则攻击者能用截获的合法请求反复冲击验签（浪费 CPU）。
        String nonceKey = NONCE_KEY_PREFIX + keyId + ":" + nonce;
        Duration ttl = nonceTtl(now, ts, signProperties.getTimestampWindowSeconds());
        return redisTemplate.opsForValue().setIfAbsent(nonceKey, "1", ttl)
                .defaultIfEmpty(Boolean.FALSE)
                .flatMap(firstTime -> {
                    if (!Boolean.TRUE.equals(firstTime)) {
                        log.warn("签名重放被拒：keyId={}, nonce={}", keyId, nonce);
                        return reject(exchange, HttpStatus.UNAUTHORIZED, "请求已被使用过（nonce 重复）");
                    }
                    return verifyAndContinue(exchange, chain, keyId, timestamp, nonce, signature);
                });
    }

    /** 取公钥 → 算规范串 → 验签 → 放行（DPoP 风格，不读请求体） */
    private Mono<Void> verifyAndContinue(ServerWebExchange exchange, WebFilterChain chain,
                                         String keyId, String timestamp, String nonce, String signature) {
        return signKeyResolver.resolve(keyId)
                .flatMap(publicKey -> doVerify(exchange, chain, publicKey, timestamp, nonce, signature))
                // ⚠️ 这个 switchIfEmpty **不能删**。
                // SignKeyResolver 在"keyId 没登记过 / 已被吊销 / 缓存里是负缓存"时会返回
                // Mono.empty()（它自己的注释写的是"调用方按验签失败处理"）。而 Reactive 链
                // 空完成时**既不写响应也不继续过滤器链**，Spring 会以 200 + 空 body 收尾 ——
                // 客户端与监控都看到 2xx，误判为"接口正常返回空"。
                // 兜底成 401 同时也满足"不区分密钥不存在与签名错误"的设计意图。
                .switchIfEmpty(reject(exchange, HttpStatus.UNAUTHORIZED, "请求签名校验失败"));
    }


    private Mono<Void> doVerify(ServerWebExchange exchange, WebFilterChain chain,
                                PublicKey publicKey,
                                String timestamp, String nonce, String signature) {
        // DPoP 风格：规范串只含 method/path/query/timestamp/nonce，**不含请求体**。
        // 报文完整性由 TLS 层负责（依据 RFC 9449），所以这里完全不碰 body ——
        // 也就不存在"响应式请求体只能读一次"与"大 body 缓存 OOM"的问题。
        // ⚠️ 查询串必须用**原始（未解码）**的那一份，不能用 getQueryParams()。
        // getQueryParams() 返回的是 URLDecoder 解过码的值，而客户端签的是它实际
        // 发出去的百分号编码形态 —— 两者只在"值里有需要编码的字符"时才不同，
        // 所以症状是"中文搜索词 / join(',') 参数全 401"，而纯英文单词照常通过，
        // 极易被误判成偶发问题。详见 RequestSignUtils#canonicalRawQuery。
        String canonical = RequestSignUtils.buildCanonicalString(
                exchange.getRequest().getMethod().name(),
                exchange.getRequest().getPath().value(),
                exchange.getRequest().getURI().getRawQuery(),
                timestamp,
                nonce);

        byte[] signatureBytes;
        try {
            signatureBytes = java.util.Base64.getUrlDecoder().decode(signature);
        } catch (IllegalArgumentException e) {
            return reject(exchange, HttpStatus.UNAUTHORIZED, "签名编码错误");
        }

        if (!RequestSignUtils.verifyP1363(publicKey, canonical, signatureBytes)) {
            log.warn("请求验签失败：keyId={}, path={}",
                    exchange.getRequest().getHeaders().getFirst(HEADER_KEY_ID),
                    exchange.getRequest().getPath().value());
            return reject(exchange, HttpStatus.UNAUTHORIZED, "请求签名校验失败");
        }

        // 验签通过。DPoP 风格下没有读过 body，所以不需要重新包装请求流，
        // 直接用原 exchange 放行即可（这也是不签 body 带来的直接好处之一）。
        return chain.filter(exchange);
    }

    /**
     * nonce 存活至请求时间戳加允许时间窗，覆盖客户端时钟超前的情况。
     * <p>TTL 最小为 1 秒，避免边界请求使用零过期时间。
     */
    static Duration nonceTtl(long now, long ts, long windowSeconds) {
        long ttlSeconds = ts + windowSeconds - now;
        return Duration.ofSeconds(Math.max(ttlSeconds, MIN_NONCE_TTL_SECONDS));
    }

    /** nonce 的最小 TTL（秒）：见 {@link #nonceTtl} 的说明，0/负数在 Redis 侧分别是"立即过期"与"报错" */
    private static final long MIN_NONCE_TTL_SECONDS = 1L;

    private String header(ServerHttpRequest request, String name) {
        return request.getHeaders().getFirst(name);
    }

    private Mono<Void> reject(ServerWebExchange exchange, HttpStatus status, String message) {
        exchange.getResponse().setStatusCode(status);
        exchange.getResponse().getHeaders().add("Content-Type", "application/json;charset=UTF-8");
        byte[] bytes = ("{\"code\":" + status.value() + ",\"msg\":\"" + message + "\"}")
                .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }

    @Override
    public int getOrder() {
        // 必须在 RequestIdRelayFilter（HIGHEST_PRECEDENCE）之后、JwtAuthenticationFilter 之前：
        // 先有 requestId 便于日志关联，再验签，最后才做 token 鉴权。
        return Ordered.HIGHEST_PRECEDENCE + 10;
    }

}
