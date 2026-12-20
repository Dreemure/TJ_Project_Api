package com.tjxt.tjcommon.Autoconfigure.Outbox;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.time.Duration;

/**
 * outbox 自动装配：写入端、发布端与消费幂等。
 * <p>启用 Relay 且具备 Spring Cloud Stream 和 Spring AMQP 时，提供等待 RabbitMQ 确认的默认发布器。</p>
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
                                  ObjectProvider<MeterRegistry> meterRegistryProvider,
                                  @Value("${spring.application.name:application}") String applicationName,
                                  @Value("${tj.outbox.relay-round-budget-ms:20000}") long roundBudgetMillis) {
        return new OutboxRelay(outboxEventMapper, publisherProvider, redisProvider,
                meterRegistryProvider, applicationName, Duration.ofMillis(roundBudgetMillis),
                Clock.systemDefaultZone(), System::nanoTime);
    }

    /**
     * 默认发布器从 {@code tj.outbox.routes.<eventType>} 找到业务绑定，通过 StreamBridge 发送并取回确认结果。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass({StreamBridge.class, CorrelationData.class})
    @ConditionalOnProperty(prefix = "tj.outbox", name = "relay-enabled", havingValue = "true")
    static class StreamOutboxConfiguration {

        @Bean
        @Primary
        @ConditionalOnMissingBean
        public OutboxPublisher streamOutboxPublisher(
                StreamBridge streamBridge, Environment environment,
                @Value("${tj.outbox.publish-confirm-timeout-ms:5000}") long confirmTimeoutMillis,
                @Value("${tj.outbox.relay-round-budget-ms:20000}") long roundBudgetMillis) {
            Duration confirmTimeout = Duration.ofMillis(confirmTimeoutMillis);
            Duration roundBudget = Duration.ofMillis(roundBudgetMillis);
            if (roundBudget.compareTo(OutboxRelay.LOCK_TTL.minus(confirmTimeout)) >= 0) {
                throw new IllegalArgumentException("Outbox 单轮预算与发布确认超时之和必须小于 Redis 租约");
            }
            return new OutboxStreamPublisher(streamBridge, environment, confirmTimeout);
        }
    }
}
