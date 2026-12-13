package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import com.tjxt.tjcommon.Utils.TraceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;

import java.time.Duration;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * MQ 链路追踪透传：发送端 消息头 ← MDC，消费端 MDC ← 消息头，消费结束清理。
 */
class MqTracePropagationTest {

    private static final String TRACE = "3f2a9c1d7b8e4a60";
    private static final String LEGACY = "0123456789abcdef0123456789abcdef";

    @AfterEach
    void clearAll() {
        RequestIdUtil.clear();
        MDC.clear();
    }

    @Test
    @DisplayName("发送端：MDC 有 traceId 时写进消息头，与 requestId 同值")
    void outboundCopiesTraceIdFromMdc() {
        RequestIdUtil.mark(TRACE);   // 真实请求里两个 key 由过滤器同时写入，值相同
        TraceContext.set(TRACE);

        Message<?> message = new TraceIdChannelInterceptor()
                .preSend(MessageBuilder.withPayload("payload").build(), new DirectChannel());

        assertEquals(TRACE, message.getHeaders().get(TRACE_ID));
        assertEquals(TRACE, message.getHeaders().get(REQUEST_ID_HEADER));
        assertEquals(TRACE, TraceContext.current(), "拦截器不应改动调用线程 MDC");
    }

    @Test
    @DisplayName("发送端：MDC 没有 traceId 时不凭空生成，消息头保持缺省")
    void outboundKeepsHeaderAbsentWithoutContext() {
        Message<?> message = new TraceIdChannelInterceptor()
                .preSend(MessageBuilder.withPayload("payload").build(), new DirectChannel());

        assertFalse(message.getHeaders().containsKey(TRACE_ID));
        assertNotNull(message.getHeaders().get(REQUEST_ID_HEADER), "老口径 requestId 仍然会补齐");
    }

    @Test
    @DisplayName("发送端：消息已带 traceId 时不覆盖上游值")
    void outboundKeepsExistingTraceId() {
        TraceContext.set(TRACE);

        Message<?> message = new TraceIdChannelInterceptor().preSend(
                MessageBuilder.withPayload("payload").setHeader(TRACE_ID, "upstream-trace-1").build(),
                new DirectChannel());

        assertEquals("upstream-trace-1", message.getHeaders().get(TRACE_ID));
    }

    @Test
    @DisplayName("消费端：消息头 → MDC，分派结束后两个 key 都清理")
    void consumerRestoresAndClearsTraceId() {
        DirectChannel channel = new DirectChannel();
        channel.addInterceptor(new MqConfig().receiveTraceIdInterceptor());
        channel.subscribe(message -> {
            assertEquals(TRACE, TraceContext.current());
            assertEquals(LEGACY, RequestIdUtil.get());
        });

        channel.send(MessageBuilder.withPayload("payload")
                .setHeader(REQUEST_ID_HEADER, LEGACY)
                .setHeader(TRACE_ID, TRACE)
                .build());

        assertNull(TraceContext.current());
        assertNull(RequestIdUtil.get());
    }

    @Test
    @DisplayName("消费端：消息没有 traceId 时退回本次 requestId，日志仍能关联上游")
    void consumerFallsBackToRequestId() {
        DirectChannel channel = new DirectChannel();
        channel.addInterceptor(new MqConfig().receiveTraceIdInterceptor());
        channel.subscribe(message -> assertEquals(LEGACY, TraceContext.current()));

        channel.send(MessageBuilder.withPayload("payload")
                .setHeader(REQUEST_ID_HEADER, LEGACY)
                .build());

        assertNull(TraceContext.current());
    }

    @Test
    @DisplayName("延迟消息：带上调用线程的 traceId，且不覆盖已有值")
    void delayedMessageCarriesTraceId() {
        DelayedMessageProcessor processor = new DelayedMessageProcessor(Duration.ofSeconds(5));

        TraceContext.set(TRACE);
        Message<?> message = processor.postProcessMessage(MessageBuilder.withPayload("payload").build());
        assertEquals(TRACE, message.getHeaders().get(TRACE_ID));
        assertEquals(5_000L, message.getHeaders().get("x-delay"));

        Message<?> alreadyTagged = processor.postProcessMessage(MessageBuilder.withPayload("payload")
                .setHeader(TRACE_ID, "upstream-trace-1")
                .build());
        assertEquals("upstream-trace-1", alreadyTagged.getHeaders().get(TRACE_ID));
    }
}
