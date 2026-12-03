package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.MarkedRunnable;
import com.tjxt.tjcommon.Utils.RequestIdUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;

/**
 * Spring Cloud Stream 消息发送助手。
 * 职责：封装 StreamBridge 发送消息，支持普通发送、延迟发送、异步发送（虚拟线程）。
 * 说明：
 *   - 需配合 RabbitMQ 延迟插件使用，且配置 spring.cloud.stream.rabbit.binder.delayed-exchange=true
 *   - 本类不作为 @Component（库内包不在业务服务扫描范围），由 MqConfig 以 @Bean 注册
 *   - 执行器按名称注入（virtualThreadExecutor，见 VirtualThreadConfig），避免多个 Executor Bean 歧义
 *   - 这里显式写 requestId 是「双保险」：即使 virtualThreadExecutor 被替换成裸执行器，
 *     消息头的链路 ID也不会丢（全局拦截器 TraceIdChannelInterceptor 是最后一道兜底）
 */
@Slf4j
public class StreamMqHelper {

    private final StreamBridge streamBridge;
    private final Executor executor;

    /**
     * 创建 Spring Cloud Stream 消息发布组件。
     *
     * @param streamBridge SCST 的消息发布入口，按绑定名选择发送配置
     * @param virtualThreadExecutor 用于异步发布消息的虚拟线程执行器
     */
    public StreamMqHelper(StreamBridge streamBridge, @Qualifier("virtualThreadExecutor") Executor virtualThreadExecutor) {
        this.streamBridge = streamBridge;
        this.executor = virtualThreadExecutor;
    }

    /**
     * 发送消息（普通，无延迟）
     *
     * @param bindingName SCST 的输出绑定名，目标交换机由绑定的 {@code destination} 决定
     * @param payload     消息体
     * @param <T>         消息类型
     * @return 消息被 SCST 发送入口接受时为 {@code true}。Broker 是否接收由发布确认判断
     */
    public <T> boolean send(String bindingName, T payload) {
        log.debug("准备发送消息，binding：{}， message：{}", bindingName, payload);
        Message<T> message = MessageBuilder.withPayload(payload)
                .setHeader(REQUEST_ID_HEADER, RequestIdUtil.getOrCreate())
                .build();
        boolean sent = streamBridge.send(bindingName, message);
        if (!sent) {
            log.error("消息发送失败，binding：{}， message：{}", bindingName, payload);
        }
        return sent;
    }

    /**
     * 发布携带 {@code x-delay} 消息头的延迟消息。
     *
     * @param bindingName 指向延迟交换机的 SCST 输出绑定名
     * @param payload     消息体
     * @param delay       延迟时长
     * @param <T>         消息类型
     * @return SCST 发送入口接受消息时为 {@code true}，Broker 是否完成发布由发布确认判断
     */
    public <T> boolean sendDelayMessage(String bindingName, T payload, Duration delay) {
        log.debug("准备发送延迟消息，binding：{}， delay：{}ms， message：{}", bindingName, delay.toMillis(), payload);
        Message<T> message = MessageBuilder.withPayload(payload)
                .setHeader(REQUEST_ID_HEADER, RequestIdUtil.getOrCreate())
                .setHeader("x-delay", delay.toMillis())
                .build();
        boolean sent = streamBridge.send(bindingName, message);
        if (!sent) {
            log.error("延迟消息发送失败，binding：{}， message：{}", bindingName, payload);
        }
        return sent;
    }

    /**
     * 将发布动作提交给虚拟线程，可同时指定延迟时间。任务中的发送异常会记录到日志。
     *
     * @param bindingName 绑定名称
     * @param payload     消息体
     * @param delayMillis 延迟毫秒数，传 {@code null} 或非正数时按普通消息发送
     * @param <T>         消息类型
     */
    public <T> void sendAsync(String bindingName, T payload, Long delayMillis) {
        // 关键：MDC 是 ThreadLocal，虚拟线程不会继承父线程的上下文，
        // 所以必须在「提交任务的这一刻」用 MarkedRunnable 抓取快照，带到虚拟线程里恢复；
        // 原来手工 MDC.put(MDC.get(...)) 的写法在 MDC 为空时会把 null 也 put 进去，且依赖执行器实现。
        CompletableFuture.runAsync(MarkedRunnable.wrap(() -> {
            try {
                if (delayMillis != null && delayMillis > 0) {
                    sendDelayMessage(bindingName, payload, Duration.ofMillis(delayMillis));
                } else {
                    send(bindingName, payload);
                }
            } catch (Exception e) {
                log.error("异步发送消息异常，payload:{}", payload, e);
            }
        }), executor);
    }

    /**
     * 将普通消息的发布动作提交给虚拟线程。
     *
     * @param bindingName 绑定名称
     * @param payload     消息体
     * @param <T>         消息类型
     */
    public <T> void sendAsync(String bindingName, T payload) {
        sendAsync(bindingName, payload, null);
    }
}
