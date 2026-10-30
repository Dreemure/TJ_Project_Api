package com.tjxt.messageservice.Config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.tjxt.messageservice.Entity.SmsThirdPlatform;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executor;

@Configuration
@EnableConfigurationProperties(MessageProperties.class)
public class MessageConfig {

    @Bean("asyncNoticeExecutor")
    public Executor asyncNoticeExecutor(
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        return virtualThreadExecutor;
    }

    @Bean("asyncSmsExecutor")
    public Executor asyncSmsExecutor(
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        return virtualThreadExecutor;
    }

    @Bean
    public Cache<String, List<SmsThirdPlatform>> platformCache() {
        return Caffeine.newBuilder()
                .initialCapacity(1)
                .maximumSize(20_00)
                .expireAfterWrite(Duration.ofMinutes(30))
                .build();
    }
}
