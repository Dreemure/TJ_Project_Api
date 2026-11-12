package com.tjxt.tjgateway.Auth;

import com.tjxt.tjgateway.Config.SignProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import reactor.core.publisher.Mono;

import java.lang.reflect.Field;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link SignKeyResolver} 进程内缓存的**上限**测试（以及"正常路径没被改坏"）。
 *
 * <p>背景：这个 map 的键是请求里带的 keyId，而签名过滤器排在 Spring Security 之前、匿名可打。
 * 负缓存本意是防缓存穿透，但没有上限时就是内存无界增长 —— 每次请求换一个随机 keyId 加一条。
 * 这里用 20000 个不同的（伪造）keyId 打一遍，断言条数始终不超过上限：
 * <b>在改动前这段断言会失败（那时会是 20000 条）</b>，所以它不是空转的。</p>
 *
 * <p>Redis 用 mock：本测试只关心本地缓存的容量行为，不需要真的连 Redis。</p>
 */
class SignKeyCacheBoundTest {

    /** 与 SignKeyResolver.MAX_LOCAL_CACHE_ENTRIES 对应 */
    private static final int MAX_LOCAL_CACHE_ENTRIES = 10_000;

    private final ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);

    @SuppressWarnings("unchecked")
    private final ReactiveValueOperations<String, String> valueOperations =
            mock(ReactiveValueOperations.class);

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean("reactiveStringRedisTemplate", ReactiveStringRedisTemplate.class, () -> redis)
            .withUserConfiguration(SignProperties.class, SignKeyResolver.class)
            .withPropertyValues("tj.sign.enabled=true");

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    @DisplayName("20000 个不同 keyId（伪造）之后，本地缓存条数仍然有上限")
    void cacheCannotGrowUnbounded() {
        // 全部查不到 → 走负缓存分支，每次都往 map 里加一条
        when(valueOperations.get(anyString())).thenReturn(Mono.empty());

        runner.run(context -> {
            SignKeyResolver resolver = context.getBean(SignKeyResolver.class);
            for (int i = 0; i < 20_000; i++) {
                resolver.resolve("forged-key-" + i).block();
            }
            assertThat(localCacheSize(resolver))
                    .as("缓存必须有上限；没有上限时这里会是 20000")
                    .isLessThanOrEqualTo(MAX_LOCAL_CACHE_ENTRIES);
        });
    }

    @Test
    @DisplayName("正常路径没被改坏：真公钥仍然被缓存，第二次解析不再回查 Redis")
    void realKeyStillCached() throws GeneralSecurityException {
        when(valueOperations.get(anyString())).thenReturn(Mono.just(p256PublicKeyBase64Url()));

        runner.run(context -> {
            SignKeyResolver resolver = context.getBean(SignKeyResolver.class);

            assertThat(resolver.resolve("real-key").block()).as("第一次：解析 Redis 里的公钥").isNotNull();
            assertThat(resolver.resolve("real-key").block()).as("第二次：应命中本地缓存").isNotNull();

            // 只查了一次 Redis —— 这就是"上限/淘汰逻辑没有把正常缓存搞坏"的证据
            verify(valueOperations, times(1)).get(anyString());
        });
    }

    /** 读私有字段只为断言容量，不参与业务逻辑 */
    private static int localCacheSize(SignKeyResolver resolver) throws Exception {
        Field field = SignKeyResolver.class.getDeclaredField("localCache");
        field.setAccessible(true);
        return ((Map<?, ?>) field.get(resolver)).size();
    }

    /** 生成一把真的 P-256 公钥（SPKI/DER 的 Base64url），模拟从 Redis 读到的正常值 */
    private static String p256PublicKeyBase64Url() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(generator.generateKeyPair().getPublic().getEncoded());
    }
}
