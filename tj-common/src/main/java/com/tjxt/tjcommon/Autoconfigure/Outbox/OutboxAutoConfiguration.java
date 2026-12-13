package com.tjxt.tjcommon.Autoconfigure.Outbox;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.Duration;

/**
 * outbox 自动装配：写入端、发布端与消费幂等。
 * <p>MQ 实现按需装配：存在 RabbitTemplate 时提供默认发布器，否则 relay 空转。</p>
 * <p>只有存在 SqlSessionFactory（接了数据库）的服务才装配，网关等无库服务自动跳过。</p>
 */
@AutoConfiguration(afterName = {
        "com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration",
        "org.mybatis.spring.boot.autoconfigure.MybatisAutoConfiguration"})
@ConditionalOnClass({OutboxEventMapper.class, SqlSessionFactory.class})
@ConditionalOnBean(SqlSessionFactory.class)
@MapperScan("com.tjxt.tjcommon.Autoconfigure.Outbox")
@EnableScheduling
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public OutboxWriter outboxWriter(OutboxEventMapper outboxEventMapper) {
        return new OutboxWriter(outboxEventMapper);
    }

    @Bean
    @ConditionalOnMissingBean
    public IdempotentConsumer idempotentConsumer(ProcessedEventMapper processedEventMapper) {
        return new IdempotentConsumer(processedEventMapper);
    }

    /**
     * processed_event 过期清理：保留天数由 {@code tj.outbox.processed-retention-days} 控制（默认 7，0=关闭）。
     */
    @Bean
    @ConditionalOnMissingBean
    public ProcessedEventCleaner processedEventCleaner(ProcessedEventMapper processedEventMapper,
                                                       @Value("${tj.outbox.processed-retention-days:7}") int retentionDays) {
        return new ProcessedEventCleaner(processedEventMapper, retentionDays);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "tj.outbox", name = "relay-enabled", havingValue = "true")
    public OutboxRelay outboxRelay(OutboxEventMapper outboxEventMapper,
                                   ObjectProvider<OutboxPublisher> publisherProvider,
                                   ObjectProvider<StringRedisTemplate> redisProvider,
                                   ObjectProvider<MeterRegistry> meterRegistryProvider) {
        return new OutboxRelay(outboxEventMapper, publisherProvider, redisProvider,
                meterRegistryProvider, 100, Duration.ofSeconds(30), Clock.systemDefaultZone());
    }

    /**
     * 默认发布器：复用业务输出绑定（StreamBridge），事件类型到绑定名由
     * {@code tj.outbox.routes.<eventType>} 配置；找不到路由会抛异常进重试/死信。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(StreamBridge.class)
    static class StreamOutboxConfiguration {

        @Bean
        @Primary
        @ConditionalOnMissingBean
        public OutboxPublisher streamOutboxPublisher(StreamBridge streamBridge,
                                                     org.springframework.core.env.Environment environment) {
            return new OutboxStreamPublisher(streamBridge, environment);
        }
    }
}
