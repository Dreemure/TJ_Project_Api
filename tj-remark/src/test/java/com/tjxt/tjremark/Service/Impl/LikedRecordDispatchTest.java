package com.tjxt.tjremark.Service.Impl;

import com.tjxt.tjcommon.Constants.MqConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.messaging.Message;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LikedRecordDispatchTest {

    private static final String QUEUE = "likes:times:type:QA";
    private static final String LOCK = QUEUE + ":dispatch-lock";

    @Mock
    private StreamBridge streamBridge;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> values;
    @Mock
    private ZSetOperations<String, String> sortedSets;
    @InjectMocks
    private LikedRecordServiceRedisImpl service;

    @BeforeEach
    void loadPendingBatch() {
        when(redis.opsForValue()).thenReturn(values);
        when(values.setIfAbsent(eq(LOCK), anyString(), eq(Duration.ofSeconds(30)))).thenReturn(true);
        when(redis.opsForZSet()).thenReturn(sortedSets);
        when(sortedSets.rangeWithScores(QUEUE, 0, 29))
                .thenReturn(Set.of(ZSetOperations.TypedTuple.of("42", 3.0)));
    }

    @Test
    void removesSnapshotAfterBrokerConfirmation() {
        respondToPublish(true);
        service.readLikedTimesAndSendMessage("QA", 30);

        verify(redis).execute(any(RedisScript.class), eq(List.of(QUEUE, LOCK)),
                anyString(), eq("42"), eq("3.0"));
        verify(redis).execute(any(RedisScript.class), eq(List.of(LOCK)), anyString());
    }

    @Test
    void keepsSnapshotAndReleasesLockWhenBrokerRejectsIt() {
        respondToPublish(false);
        assertThrows(IllegalStateException.class, () -> service.readLikedTimesAndSendMessage("QA", 30));

        verify(redis, never()).execute(any(RedisScript.class), eq(List.of(QUEUE, LOCK)),
                anyString(), eq("42"), eq("3.0"));
        verify(redis).execute(any(RedisScript.class), eq(List.of(LOCK)), anyString());
    }

    private void respondToPublish(boolean confirmed) {
        when(streamBridge.send(eq(MqConstants.Binding.LIKE_RECORD_OUT), any(Message.class)))
                .thenAnswer(invocation -> {
                    Message<?> message = invocation.getArgument(1);
                    var correlation = message.getHeaders()
                            .get(AmqpHeaders.PUBLISH_CONFIRM_CORRELATION, CorrelationData.class);
                    correlation.getFuture().complete(new CorrelationData.Confirm(confirmed, null));
                    return true;
                });
    }
}
