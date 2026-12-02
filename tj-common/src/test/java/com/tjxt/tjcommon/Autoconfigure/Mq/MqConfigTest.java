package com.tjxt.tjcommon.Autoconfigure.Mq;

import com.tjxt.tjcommon.Utils.RequestIdUtil;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.integration.channel.DirectChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.support.MessageBuilder;

import static com.tjxt.tjcommon.Constants.Constant.REQUEST_ID_HEADER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MqConfigTest {

    @Test
    void clearsRequestIdAfterSuccessfulDispatch() {
        DirectChannel channel = inboundChannel();
        channel.subscribe(message -> assertEquals("reply-request", RequestIdUtil.get()));

        try (MDC.MDCCloseable ignored = MDC.putCloseable("test-context", "keep")) {
            assertTrue(channel.send(MessageBuilder.withPayload(10086L)
                    .setHeader(REQUEST_ID_HEADER, "reply-request")
                    .build()));
            assertNull(RequestIdUtil.get());
            assertEquals("keep", MDC.get("test-context"));
        } finally {
            RequestIdUtil.clear();
        }
    }

    @Test
    void clearsRequestIdWhenConsumerThrows() {
        DirectChannel channel = inboundChannel();
        channel.subscribe(message -> {
            assertEquals("reply-request", RequestIdUtil.get());
            throw new IllegalStateException("Failed to handle reply");
        });

        try {
            assertThrows(MessageDeliveryException.class, () -> channel.send(MessageBuilder.withPayload(10086L)
                    .setHeader(REQUEST_ID_HEADER, "reply-request")
                    .build()));
            assertNull(RequestIdUtil.get());
        } finally {
            RequestIdUtil.clear();
        }
    }

    private DirectChannel inboundChannel() {
        DirectChannel channel = new DirectChannel();
        channel.addInterceptor(new MqConfig().receiveTraceIdInterceptor());
        return channel;
    }
}
