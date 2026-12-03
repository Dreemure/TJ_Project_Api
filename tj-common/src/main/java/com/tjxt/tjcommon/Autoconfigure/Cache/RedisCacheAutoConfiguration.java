package com.tjxt.tjcommon.Autoconfigure.Cache;

import com.tjxt.tjcommon.Cache.CacheProperties;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Autoconfigure.Redisson.RedissonConfig;
import com.tjxt.tjcommon.Autoconfigure.Security.FieldEncryptionAutoConfiguration;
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
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 为已配置 Spring Data Redis 和 Redisson 的服务装配统一读缓存。
 *
 * <p>Spring Boot 在 Redis、Redisson 和字段加密的自动配置之后处理本类，将
 * {@code tj.cache.*} 绑定到 {@link CacheProperties}，并注册默认的 {@link RedisCacheHelper}。</p>
 *
 * <p>{@code tj.cache.enabled=false} 时仍提供缓存组件供业务注入。组件会跳过缓存读写
 * 和重建锁，读穿查询直接调用业务传入的数据源。</p>
 */
@AutoConfiguration(
        after = {RedissonConfig.class, FieldEncryptionAutoConfiguration.class},
        afterName = "org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration")
@ConditionalOnClass({StringRedisTemplate.class, RedissonClient.class})
@ConditionalOnBean({StringRedisTemplate.class, RedissonClient.class})
@EnableConfigurationProperties(CacheProperties.class)
public class RedisCacheAutoConfiguration {

    /**
     * 创建默认的读缓存组件。服务自定义同类型组件时，由服务提供。
     *
     * @param redisTemplate 缓存字符串的读写入口
     * @param redissonClient 缓存未命中时获取分布式重建锁
     * @param properties 缓存开关、Key 前缀、有效期和重建锁策略
     * @param encryptionProperties 缓存值使用的字段加密开关
     * @param fieldCrypto 缓存值的加解密组件
     * @param meterRegistryProvider 应用指标注册器，缺省时使用本地内存注册器
     * @return 供业务服务调用的读缓存组件
     */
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
