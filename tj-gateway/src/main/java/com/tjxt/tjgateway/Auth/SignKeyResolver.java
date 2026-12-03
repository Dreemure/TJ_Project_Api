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
 * 从 Redis 响应式读取签名公钥，并做有限时间的本地缓存。
 * <p>吊销生效可能延迟至缓存到期；损坏公钥须移出缓存。
 * <p>启用条件与 RequestSignFilter 保持一致，避免装配缺失。
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "tj.sign.enabled", havingValue = "true")
public class SignKeyResolver {

    /**
     * 限制本地公钥与负缓存条数，防止随机 keyId 导致内存持续增长。
     * <p>先清过期项，仍超限时清空缓存；后续请求重新查询 Redis。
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
     * @param keyId 使用的密钥标识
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
