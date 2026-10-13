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
 * 请求签名验证过滤器（协议见 {@code docs/request-signing.md}）。
 *
 * <h3>默认关闭，按路径启用</h3>
 * <p>{@code tj.sign.enabled=false} 时本过滤器**完全不生效**（连 Bean 都不创建）——
 * 这是刻意的默认值：客户端还在逐步接入签名，一上来就强制会让未接入的客户端直接不可用，
 * 也就是"不能影响既有功能"。启用后也支持按路径**白名单/黑名单**细调。</p>
 *
 * <h3>DPoP 风格：不读请求体（这是本实现的简化关键）</h3>
 * <p>规范串只含 {@code METHOD / PATH / QUERY / TIMESTAMP / NONCE}，**不含 body 摘要**。
 * 依据是 RFC 9449 的立场 —— 报文完整性由 TLS 层负责，应用层签名只做
 * "绑定发送者 + 防重放"。详见 {@code docs/request-signing.md} §3。</p>
 *
 * <p><b>这个选择省掉了两个真实的坑</b>（初版设计签 body 时都踩到了）：
 * <ol>
 *   <li><b>响应式请求体是一次性流</b>：读完必须重新包装成
 *       {@code ServerHttpRequestDecorator} 才能让下游 Controller 读到参数，
 *       否则表现为"接口突然收不到参数"而日志一片空白；</li>
 *   <li><b>全量缓存大 body 有 OOM 风险</b>：只能设上限，超限就得"跳过校验"，
 *       从而留下一个说不清的安全缺口。</li>
 * </ol>
 * 不签 body 之后，网关对请求体是**完全透明的**，既不消费也不缓存。</p>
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
        Duration ttl = Duration.ofSeconds(signProperties.getTimestampWindowSeconds());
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
