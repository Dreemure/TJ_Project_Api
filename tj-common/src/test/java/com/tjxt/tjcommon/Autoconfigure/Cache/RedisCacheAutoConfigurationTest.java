package com.tjxt.tjcommon.Autoconfigure.Cache;

import com.alibaba.fastjson2.TypeReference;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Security.FieldEncryptionProperties;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class RedisCacheAutoConfigurationTest {

    @Test
    @DisplayName("关闭读缓存时仍注册 Helper，查询直接回源")
    void disabledCacheKeepsHelperAndBypassesRedis() {
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        RedissonClient redissonClient = mock(RedissonClient.class);
        FieldEncryptionProperties encryptionProperties = new FieldEncryptionProperties();

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(RedisCacheAutoConfiguration.class))
                .withBean(StringRedisTemplate.class, () -> redisTemplate)
                .withBean(RedissonClient.class, () -> redissonClient)
                .withBean(FieldEncryptionProperties.class, () -> encryptionProperties)
                .withBean(SensitiveFieldCrypto.class, () -> new SensitiveFieldCrypto(encryptionProperties))
                .withPropertyValues("tj.cache.enabled=false")
                .run(context -> {
                    RedisCacheHelper helper = context.getBean(RedisCacheHelper.class);
                    clearInvocations(redisTemplate, redissonClient);

                    TypeReference<Long> type = new TypeReference<>() {};
                    assertEquals(42L, helper.getOrLoad("test:42", type, null, null, () -> 42L));
                    assertEquals(List.of(42L, 7L), helper.getOrLoadBatch(
                            List.of(42L, 7L, 42L), id -> "test:" + id, type, null, null,
                            ids -> List.of(7L, 42L), Function.identity()));
                    assertFalse(helper.lookup("test:42", type).hit());
                    helper.put("test:42", 42L, null);
                    helper.evictAfterCommit("test:42");

                    verifyNoInteractions(redisTemplate, redissonClient);
                });
    }
}
