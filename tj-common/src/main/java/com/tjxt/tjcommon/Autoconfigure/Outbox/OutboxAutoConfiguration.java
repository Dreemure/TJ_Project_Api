package com.tjxt.tjcommon.Autoconfigure.Outbox;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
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

    @Bean
    @ConditionalOnMissingBean
    public OutboxRelay outboxRelay(OutboxEventMapper outboxEventMapper,
                                   ObjectProvider<OutboxPublisher> publisherProvider,
                                   ObjectProvider<StringRedisTemplate> redisProvider,
                                   ObjectProvider<MeterRegistry> meterRegistryProvider) {
        return new OutboxRelay(outboxEventMapper, publisherProvider, redisProvider,
                meterRegistryProvider, 100, Duration.ofSeconds(30), Clock.systemDefaultZone());
    }

    /**
     * 默认发布器：RabbitTemplate 发送到 tj.outbox 交换机，routing key 为事件类型。
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RabbitTemplate.class)
    static class RabbitOutboxConfiguration {

        @Bean
        @ConditionalOnMissingBean
        public OutboxPublisher rabbitOutboxPublisher(RabbitTemplate rabbitTemplate) {
            return (routingKey, payload) -> rabbitTemplate.convertAndSend("tj.outbox", routingKey, payload);
        }
    }
}
