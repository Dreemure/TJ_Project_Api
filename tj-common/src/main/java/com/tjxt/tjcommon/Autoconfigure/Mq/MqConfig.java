package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import com.tjxt.tjcommon.Utils.TraceContext;
import org.jspecify.annotations.NonNull; //非空注解，用来告诉编译器这个参数不应该为 null
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Qualifier; // 当容器里有多个同类型 Bean 时，用 @Qualifier("beanName") 指定要注入哪一个
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass; // @ConditionalOnClass：classpath 里存在某个类时，这个配置/Bean 才生效
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean; // @ConditionalOnMissingBean：容器里没有某个类型的 Bean 时，才注册这个 Bean
import org.springframework.cloud.stream.function.StreamBridge; // Spring Cloud Stream 提供的编程式发送消息工具
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.integration.config.GlobalChannelInterceptor; // 全局拦截器注解：只有标注了它，ChannelInterceptor 才会被全局应用；patterns 匹配 channel 的 Bean 名
import org.springframework.messaging.Message; // Spring 消息抽象，包含 payload（消息体）和 headers（消息头）
import org.springframework.messaging.MessageChannel; // 消息通道，消息的发送/接收都经过它
import org.springframework.messaging.converter.MessageConverter; // 消息体与字节/JSON 之间的转换器。这里用它做 @ConditionalOnClass 的判断条件，确保 Spring Messaging 在 classpath 上
import org.springframework.messaging.support.ChannelInterceptor; // 通道拦截器，可以在消息发送前后做处理

import java.util.concurrent.Executor;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;

/**
 * Spring Cloud Stream 消息公共配置。
 * 职责：
 *   1. 注册消费端/发送端的 TraceId 拦截器（@GlobalChannelInterceptor 生效，按 patterns 应用到 channel）
 *   2. 注册消息发送助手 StreamMqHelper（依赖 StreamBridge + 虚拟线程执行器）
 * 说明：
 *   - 拦截器 Bean **必须**标注 @GlobalChannelInterceptor 才会被 Spring Integration 全局应用
 *   - 发送端只做「MDC → 消息头」，消费端只做「消息头 → MDC」；方向保持单向，互不越界
 */
@Configuration
@ConditionalOnClass({ StreamBridge.class, MessageConverter.class })
public class MqConfig {

    /**
     * 将输入消息的 requestId 写入消费线程 MDC；缺失时生成新值。
     * <p>消息头跟着消息走(随MQ处理)，MDC 跟着当前线程走。消息重投时，消费线程会重新从消息头读取 requestId。
     * <p>仅匹配 *-in-* 通道。同步分派完成后清理当前线程的 requestId，避免线程复用串号。
     * @return 渠道拦截器
     */
    @Bean
    @GlobalChannelInterceptor(patterns = "*-in-*")
    public ChannelInterceptor receiveTraceIdInterceptor() {
        return new ChannelInterceptor() {
            @Override
            public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
                // 从消息头中取出 requestId（REQUEST_ID_HEADER 的字符串值 "requestId" 作为 key）
                Object header = message.getHeaders().get(REQUEST_ID_HEADER);
                String requestId = (header == null) ? null : header.toString();
                // 没有则生成：本消费线程的 MDC 一定要有值，且不能被上一条消息的残留值污染
                if (requestId == null || requestId.isBlank()) {
                    requestId = RequestIdUtil.generate();
                }
                RequestIdUtil.mark(requestId);
                // 链路追踪头同样落到 MDC：合法则沿用，缺失时退回本次 requestId，消费日志才能关联到上游
                Object traceHeader = message.getHeaders().get(TRACE_ID);
                String traceId = (traceHeader == null) ? null : traceHeader.toString();
                TraceContext.set(TraceContext.isValid(traceId) ? traceId : requestId);
                // 消息本身不变，仅做 MDC 设置
                return message;
            }

            /**
             * 同步分派结束后清理本次消费的 requestId / traceId。
             * <p>正常返回和抛异常时都会执行，避免复用的线程把旧编号带到后续日志。
             * 只移除这两个 key，保留 MDC 中的其他字段。
             */
            @Override
            public void afterSendCompletion(
                    @NonNull Message<?> message,
                    @NonNull MessageChannel channel,
                    boolean sent,
                    @Nullable Exception exception) {
                RequestIdUtil.clear();
                TraceContext.clear();
            }
        };
    }

    /**
     * 发送端拦截器：为出站消息注入 requestId（来源：MDC，取不到则生成）。
     * <p>只写消息头、不写 MDC：它跑在调用方线程（Tomcat / 定时任务 / 消费线程）上，
     * 往这些线程的 MDC 里塞值会污染调用方后续日志，而拦截器本身没有清理时机。
     * @return traceID渠道拦截器
     */
    @Bean
    @GlobalChannelInterceptor(patterns = "*")
    @ConditionalOnMissingBean(TraceIdChannelInterceptor.class)
    public TraceIdChannelInterceptor traceIdChannelInterceptor() {
        return new TraceIdChannelInterceptor();
    }

    /**
     * 消息体 JSON 转换器（fastjson2，替代 SCSt 内置的 Jackson 实现）。
     * <p>SCSt 会把自定义 MessageConverter 插到转换器栈的最前面，因此本 Bean 会优先命中
     * {@code application/json}，让 MQ 与 HTTP 两层都用 fastjson2 编解码。</p>
     * <p>作用范围：只影响 MQ 消息体，不影响 HTTP 的 {@code HttpMessageConverter}。</p>
     * @return 消息转换器
     */
    @Bean
    @ConditionalOnMissingBean(MessageConverter.class)
    public MessageConverter fastjson2MessageConverter() {
        return new Fastjson2MessageConverter();
    }

    /**
     * 消息发送助手（普通/延迟/异步发送）。
     * @param streamBridge 传入的流式bridge
     * @param virtualThreadExecutor 传入的virtual线程执行器
     * @return 流式消息helper
     */
    @Bean
    @ConditionalOnClass(StreamBridge.class)
    @ConditionalOnMissingBean(StreamMqHelper.class)
    public StreamMqHelper streamMqHelper(StreamBridge streamBridge,
        @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        return new StreamMqHelper(streamBridge, virtualThreadExecutor);
    }
}
