package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import com.tjxt.tjcommon.Utils.TraceContext;
import org.jspecify.annotations.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.core.MessagePostProcessor;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Duration;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;

/**
 * 延迟消息处理器。
 * 职责：注入链路追踪ID(requestId / traceId) + 设置RabbitMQ延迟头(x-delay)。
 * 使用：new DelayedMessageProcessor(duration).postProcessMessage(msg)。
 * 说明：
 *   - 已有 requestId 时不覆盖，保证消费后再转发的场景链路不被打断（与 TraceIdChannelInterceptor 行为一致）
 *   - **只写消息头，不写 MDC**：本类由业务线程调用，往 MDC 写值会污染调用方后续日志
 * 注意：需启用RabbitMQ延迟插件及spring.cloud.stream.rabbit.binder.delayed-exchange=true。
 */
public class DelayedMessageProcessor implements MessagePostProcessor {

    private final long delayMillis;

    /**
     * 初始化延迟消息处理器所需的依赖与配置。
     *
     * @param delay 传入的延迟
     */
    public DelayedMessageProcessor(Duration delay) {
        this.delayMillis = delay.toMillis();
    }

    @Override
    public @NonNull Message<?> postProcessMessage(@NonNull Message<?> message) {
        // 已有链路ID则保留（例如消费后再投递延迟消息），避免凭空开一条新链路
        Object existing = message.getHeaders().get(REQUEST_ID_HEADER);
        String traceId = (existing == null) ? RequestIdUtil.getOrCreate() : existing.toString();
        String mdcTraceId = TraceContext.current(); // 新增口径：调用线程的 traceId 一并带上

        MessageBuilder<?> messageBuilder = MessageBuilder.fromMessage(message)
                .setHeader(REQUEST_ID_HEADER, traceId)   // 链路追踪ID
                .setHeader("x-delay", delayMillis);      // RabbitMQ延迟插件专用头
        if (mdcTraceId != null && !message.getHeaders().containsKey(TRACE_ID)) {
            messageBuilder.setHeader(TRACE_ID, mdcTraceId);
        }
        return messageBuilder.build();
    }
}
