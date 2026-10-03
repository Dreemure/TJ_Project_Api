package com.tjxt.tjcommon.Autoconfigure.Mq;

/**
 * 占位说明类（已废弃，可直接删除本文件）。
 *
 * <p>本文件原本注册的是 <b>Spring AMQP</b> 的 {@code Jackson2JsonMessageConverter}，
 * 用途是让原生 {@code @RabbitListener} 能接收 JSON 消息体。</p>
 *
 * <p>项目已统一改为<b>纯 Spring Cloud Stream</b>：不再使用任何 Spring AMQP 组件
 * （原生 {@code @RabbitListener} 已全部改写成 {@code @Bean Consumer<T>}），
 * 因此 AMQP 层的转换器不再需要。消息体转换改由
 * {@link Fastjson2MessageConverter} 提供（Bean 注册见 {@link MqConfig}）。</p>
 *
 * <p>本类不含任何 Bean，也没有被登记进
 * {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}，
 * 保留它只是为了不遗留"引用了 AMQP 类"的编译错误。可直接删除整个文件。</p>
 */
final class RabbitJsonMessageConverterConfig {

    private RabbitJsonMessageConverterConfig() {
    }
}
