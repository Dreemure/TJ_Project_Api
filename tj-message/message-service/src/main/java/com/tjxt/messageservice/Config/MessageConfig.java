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

/**
 * 装配消息相关的 Spring 组件。
 */
@Configuration
@EnableConfigurationProperties(MessageProperties.class)
public class MessageConfig {

    /**
     * 配置异步投递通知使用的执行器。
     *
     * @param virtualThreadExecutor 传入的virtual线程执行器
     * @return 执行器
     */
    @Bean("asyncNoticeExecutor")
    public Executor asyncNoticeExecutor(
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        return virtualThreadExecutor;
    }

    /**
     * 配置异步发送短信使用的执行器。
     *
     * @param virtualThreadExecutor 传入的virtual线程执行器
     * @return 执行器
     */
    @Bean("asyncSmsExecutor")
    public Executor asyncSmsExecutor(
            @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        return virtualThreadExecutor;
    }

    /**
     * 配置短信第三方平台信息的缓存。
     *
     * @return 缓存
     */
    @Bean
    public Cache<String, List<SmsThirdPlatform>> platformCache() {
        return Caffeine.newBuilder()
                .initialCapacity(1)
                .maximumSize(20_00)
                .expireAfterWrite(Duration.ofMinutes(30))
                .build();
    }
}
