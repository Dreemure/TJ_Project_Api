package com.tjxt.tjgateway.Auth;

import com.tjxt.tjcommon.Utils.SignKeyCacheKeys;
import com.tjxt.tjgateway.Config.SignProperties;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 签名公钥解析器（带本地缓存）。
 *
 * <h3>为什么走 Redis 而不是查库或调 auth 接口</h3>
 * <ul>
 *   <li><b>不查库</b>：网关连的是自己的库；跨库查 auth 的表会把网关与 auth 的表结构绑死。</li>
 *   <li><b>不调 auth 的 HTTP 接口</b>：这是**每个请求**都要做的事，多一次网络往返会直接体现在
 *       网关延迟上；而且响应式链路里做阻塞 HTTP 调用是明确的性能陷阱
 *       （现有 {@code JwksPublicKeyProvider} 用的是阻塞 HttpClient，但它是低频定时刷新，
 *       与本场景性质不同，不能照搬）。</li>
 *   <li><b>走 Redis</b>：auth 在<b>登记/吊销时</b>把公钥写入 Redis（见 {@code SignKeyCacheKeys}），
 *       网关只需要读一个 key。既非阻塞（{@code ReactiveStringRedisTemplate}），又不查库。</li>
 * </ul>
 *
 * <h3>两级缓存</h3>
 * <p>Redis 之上再加一层进程内缓存（{@code ConcurrentHashMap}）：同一把密钥在
 * {@code publicKeyCacheSeconds} 内只解析一次。
 * <b>代价要说清</b>：吊销密钥后，已缓存的网关节点最多还有这么久的窗口能验签通过。
 * 因此该值不宜大（默认 300 秒），且吊销属于应急手段时应配合重启/清缓存。</p>
 *
 * <h3>解析失败的处理</h3>
 * <p>缓存里存的公钥如果解不开（格式损坏），必须**从缓存移除**再报错 ——
 * 否则这个坏值会被反复命中，导致该 keyId 永久无法使用。</p>
 *
 * <h3>与 {@code tj.sign.enabled} 的关系</h3>
 * <p>本类与 {@link RequestSignFilter} 用**完全相同**的 {@code @ConditionalOnProperty}：
 * 开关关闭时两者都不创建。这样 {@code SignProperties} / {@code application.yaml} 里
 * "关闭状态下 Bean 根本不会创建、是零开销"这句话才真的成立 ——
 * 否则本类照样实例化、{@code @PostConstruct} 还会打印"验签已启用"，日志与实际状态相反。
 * 两个条件必须一致：本类只被 {@link RequestSignFilter} 注入，
 * 条件不同才会出现"过滤器建了、解析器没建"的启动失败。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "tj.sign.enabled", havingValue = "true")
public class SignKeyResolver {

    /**
     * 进程内缓存的**条数上限**。
     *
     * <p>为什么必须有上限：这个 map 的键是**请求里带的 keyId**，而签名过滤器排在 Spring Security
     * 之前、匿名就能打（只要 {@code tj.sign.enabled=true}）。负缓存（记住"没有这把密钥"）
     * 本意是防缓存穿透，但没有上限时它换来的就是内存无界增长 —— 每次请求换一个随机 keyId
     * 就能稳定加一条，攻击者用很小的成本即可把网关堆到 OOM。</p>
     *
     * <p>为什么取 10000：
     * <ul>
     *   <li><b>正常规模算得出上界</b>：单用户最多 10 把密钥
     *       （见 {@code UserSignKeyServiceImpl.MAX_KEYS_PER_USER}），而条目 TTL 只有 300s，
     *       所以缓存里只可能是"最近 5 分钟内发过请求的密钥"，几千个活跃用户也就几千条。</li>
     *   <li><b>内存可控</b>：每条几百字节（keyId ≤ 64 字符 + 公钥对象 + map 节点），
     *       10000 条是**个位数 MB**，相对网关堆可以忽略。</li>
     *   <li><b>攻击成本不低</b>：填满它至少要 10000 次"不同 keyId"的请求，每次还得先过一遍 Redis。</li>
     * </ul>
     *
     * <p>淘汰策略：先清**已过期**的条目（它们本就没有价值），仍然超限才整体清空。
     * 整体清空**只损失性能、不影响正确性**（下一个请求回查 Redis 即可拿到同样的结果），
     * 所以这是一条明确接受的降级路径，而不是正确性问题。
     */
    private static final int MAX_LOCAL_CACHE_ENTRIES = 10_000;

    private final SignProperties signProperties;
    private final ReactiveStringRedisTemplate redisTemplate;

    /** keyId → (公钥, 过期时刻) */
    private final ConcurrentHashMap<String, CachedKey> localCache = new ConcurrentHashMap<>();

    @PostConstruct
    void init() {
        log.info("请求签名验签已启用：时间窗 {}s，公钥缓存 {}s（DPoP 风格，不校验请求体）",
                signProperties.getTimestampWindowSeconds(),
                signProperties.getPublicKeyCacheSeconds());
    }

    /**
     * 取公钥。
     *
     * @return 公钥；密钥不存在/已停用/格式损坏时返回 {@link Mono#empty()}
     *         （调用方按"验签失败"处理，**不要**区分"密钥不存在"与"签名错误"对外暴露 ——
     *          那会变成探测接口：攻击者能据此枚举哪些 keyId 是有效的）
     */
    public Mono<PublicKey> resolve(String keyId) {
        if (!StringUtils.hasText(keyId)) {
            return Mono.empty();
        }

        CachedKey cached = localCache.get(keyId);
        if (cached != null && !cached.expired()) {
            return cached.publicKey() == null ? Mono.empty() : Mono.just(cached.publicKey());
        }

        String redisKey = SignKeyCacheKeys.publicKey(keyId);
        return redisTemplate.opsForValue().get(redisKey)
                .flatMap(base64 -> parse(keyId, base64))
                // 缓存未命中：记住"没有这把密钥"（用 null 占位），避免不存在的 keyId
                // 被反复打 Redis —— 否则伪造 keyId 就能变成一个廉价的缓存穿透攻击
                .switchIfEmpty(Mono.fromRunnable(() -> cache(keyId, null)));
    }

    private Mono<PublicKey> parse(String keyId, String base64UrlPublicKey) {
        try {
            byte[] der = Base64.getUrlDecoder().decode(base64UrlPublicKey);
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
            cache(keyId, key);
            return Mono.just(key);
        } catch (Exception e) {
            // 坏值必须从缓存清掉，否则会被反复命中导致该 keyId 永久不可用
            log.error("签名公钥解析失败，已从缓存移除：keyId={}", keyId, e);
            redisTemplate.delete(SignKeyCacheKeys.publicKey(keyId)).subscribe();
            localCache.remove(keyId);
            return Mono.empty();
        }
    }

    private void cache(String keyId, PublicKey publicKey) {
        if (localCache.size() >= MAX_LOCAL_CACHE_ENTRIES) {
            evictIfFull();
        }
        localCache.put(keyId, new CachedKey(publicKey,
                System.currentTimeMillis() + signProperties.getPublicKeyCacheSeconds() * 1000));
    }

    /**
     * 缓存满了才调用的清理（不在读路径上，不影响正常请求的延迟）。
     *
     * <p>两步走：先清已过期项；这些清完仍然满，说明是"短时间内塞进大量不同 keyId"
     * （正常流量到不了这个量，基本可以判定是伪造 keyId 的扫缓存行为），此时整体清空。</p>
     */
    private void evictIfFull() {
        localCache.entrySet().removeIf(entry -> entry.getValue().expired());
        if (localCache.size() >= MAX_LOCAL_CACHE_ENTRIES) {
            localCache.clear();
            log.warn("签名公钥本地缓存已达上限 {} 条，已整体清空（多见于伪造 keyId 刷缓存）；"
                    + "不影响正确性，后续请求回查 Redis", MAX_LOCAL_CACHE_ENTRIES);
        }
    }

    /** 进程内缓存条目 */
    private record CachedKey(PublicKey publicKey, long expireAt) {
        boolean expired() {
            return System.currentTimeMillis() > expireAt;
        }
    }
}
