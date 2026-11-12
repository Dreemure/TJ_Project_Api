package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import org.jspecify.annotations.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;

/**
 * 为出站消息补充 requestId，已有值时保持不变。
 * <p>只写消息头，不修改调用线程的 MDC；线程上下文由入口负责清理。
 */
public class TraceIdChannelInterceptor implements ChannelInterceptor {

    @Override
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        // 1. 已有链路ID：保持原样，避免覆盖上游传下来的值
        if (message.getHeaders().containsKey(REQUEST_ID_HEADER)) return message;
        // 2. 取 MDC 中的链路ID，没有则生成（只用于写消息头，不回写 MDC）
        String traceId = RequestIdUtil.getOrCreate();

        // 3. Spring Messaging 的 Message 不可变，需要重新构建
        return MessageBuilder.fromMessage(message)
                .setHeader(REQUEST_ID_HEADER, traceId)
                .build();
    }
}
