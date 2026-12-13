package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import com.tjxt.tjcommon.Utils.TraceContext;
import org.jspecify.annotations.NonNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;

/**
 * 为出站消息补充 requestId / traceId，已有值时保持不变。
 * <p>traceId 只在调用线程 MDC 里有值时才写，不生成新值：把链路延续到消费端，而不是凭空开一条新链路。
 * <p>只写消息头，不修改调用线程的 MDC；线程上下文由入口负责清理。
 */
public class TraceIdChannelInterceptor implements ChannelInterceptor {

    @Override
    public Message<?> preSend(@NonNull Message<?> message, @NonNull MessageChannel channel) {
        boolean changed = false;
        // 1. 已有 requestId：保持原样，避免覆盖上游传下来的值
        MessageBuilder<?> builder = MessageBuilder.fromMessage(message);
        if (!message.getHeaders().containsKey(REQUEST_ID_HEADER)) {
            // 2. 取 MDC 中的链路ID，没有则生成（只用于写消息头，不回写 MDC）
            builder.setHeader(REQUEST_ID_HEADER, RequestIdUtil.getOrCreate());
            changed = true;
        }
        // 3. traceId 与 requestId 并行传递，消费端看到的是同一次请求
        String traceId = TraceContext.current();
        if (traceId != null && !message.getHeaders().containsKey(TRACE_ID)) {
            builder.setHeader(TRACE_ID, traceId);
            changed = true;
        }

        // 4. Spring Messaging 的 Message 不可变，有改动才重新构建
        return changed ? builder.build() : message;
    }
}
