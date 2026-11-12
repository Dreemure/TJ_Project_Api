package com.tjxt.tjcommon.Autoconfigure.Cache;

import com.tjxt.tjcommon.Cache.CacheProperties;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Autoconfigure.Security.FieldEncryptionAutoConfiguration;
import com.tjxt.tjcommon.Autoconfigure.Redisson.RedissonConfig;
import com.tjxt.tjcommon.Security.FieldEncryptionProperties;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

@AutoConfiguration(
        after = {RedissonConfig.class, FieldEncryptionAutoConfiguration.class},
        afterName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration")
@ConditionalOnClass({StringRedisTemplate.class, RedissonClient.class})
@ConditionalOnBean({StringRedisTemplate.class, RedissonClient.class})
@ConditionalOnProperty(prefix = "tj.cache", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(CacheProperties.class)
public class RedisCacheAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public RedisCacheHelper redisCacheHelper(
            StringRedisTemplate redisTemplate,
            RedissonClient redissonClient,
            CacheProperties properties,
            FieldEncryptionProperties encryptionProperties,
            SensitiveFieldCrypto fieldCrypto,
            ObjectProvider<MeterRegistry> meterRegistryProvider) {
        MeterRegistry meterRegistry = meterRegistryProvider.getIfAvailable(SimpleMeterRegistry::new);
        return new RedisCacheHelper(
                redisTemplate, redissonClient, properties,
                encryptionProperties, fieldCrypto, meterRegistry);
    }
}
