package com.tjxt.tjremark.Service.Impl;

import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.LearningGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Constants.LikeBizType;
import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;
import com.tjxt.tjremark.Model.Dto.LikeRecordFormDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.cloud.stream.function.StreamBridge;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LikedRecordAsyncNoticeTest {

    @AfterEach
    void cleanContext() {
        UserContext.removeUser();
        MDC.clear();
    }

    @Test
    @DisplayName("addLikeRecord 异步派发 getBizOwner 与 createInboxNotice，不阻塞主线程且透传上下文")
    void addLikeRecordDispatchesOwnerLookupAndNoticeAsynchronously() throws Exception {
        StreamBridge streamBridge = mock(StreamBridge.class);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        LearningGrpcClient learningClient = mock(LearningGrpcClient.class);
        MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);

        CountDownLatch ownerLookupStarted = new CountDownLatch(1);
        CountDownLatch releaseOwnerLookup = new CountDownLatch(1);
        CountDownLatch noticeCompleted = new CountDownLatch(1);
        AtomicReference<Boolean> ranOnVirtual = new AtomicReference<>();
        AtomicReference<Long> seenUser = new AtomicReference<>();
        AtomicReference<String> seenRequestId = new AtomicReference<>();
        AtomicBoolean noticeCalledBeforeRelease = new AtomicBoolean(false);

        when(learningClient.getBizOwner(700L, LikeBizType.NOTE)).thenAnswer(invocation -> {
            ranOnVirtual.set(Thread.currentThread().isVirtual());
            seenUser.set(UserContext.getUser());
            seenRequestId.set(MDC.get("requestId"));
            ownerLookupStarted.countDown();
            assertTrue(releaseOwnerLookup.await(5, TimeUnit.SECONDS));
            return new BizOwnerDTO(88L, 1001L, 2002L);
        });

        doAnswer(invocation -> {
            if (releaseOwnerLookup.getCount() > 0) {
                noticeCalledBeforeRelease.set(true);
            }
            noticeCompleted.countDown();
            return null;
        }).when(messageClient).createInboxNotice(
                eq(88L),
                eq(InboxNoticeType.NOTE),
                eq("收到新的笔记点赞"),
                eq("有人赞了你的笔记，点击查看"),
                eq(1001L),
                eq(InboxJumpType.LEARNING),
                eq("2002"));

        UserContext.setUser(66L);
        MDC.put("requestId", "like-async-req-1");

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            LikedRecordServiceRedisImpl service = new LikedRecordServiceRedisImpl(
                    streamBridge, redisTemplate, learningClient, messageClient, vtExecutor);

            LikeRecordFormDTO form = new LikeRecordFormDTO();
            form.setBizId(700L);
            form.setBizType(LikeBizType.NOTE);
            form.setLiked(true);

            // 主线程必须在 getBizOwner 放行前立即返回
            service.addLikeRecord(form);
            assertTrue(ownerLookupStarted.await(5, TimeUnit.SECONDS), "异步通知任务应已在虚拟线程启动");
            assertEquals(1L, noticeCompleted.getCount(), "下游未放行前通知尚未完成，证明主线程未被阻塞");

            releaseOwnerLookup.countDown();
            assertTrue(noticeCompleted.await(5, TimeUnit.SECONDS), "放行后应完成站内信投递");
            assertFalse(noticeCalledBeforeRelease.get());
            assertEquals(Boolean.TRUE, ranOnVirtual.get());
            assertEquals(66L, seenUser.get());
            assertEquals("like-async-req-1", seenRequestId.get());
        }
    }

    @Test
    @DisplayName("getBizOwner 或 createInboxNotice 抛出异常时不影响点赞主流程")
    void downstreamFailuresDoNotAffectLikeRecord() throws Exception {
        StreamBridge streamBridge = mock(StreamBridge.class);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        LearningGrpcClient learningClient = mock(LearningGrpcClient.class);
        MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);

        CountDownLatch ownerFailed = new CountDownLatch(1);
        when(learningClient.getBizOwner(701L, LikeBizType.QA)).thenAnswer(invocation -> {
            ownerFailed.countDown();
            throw new RuntimeException("learning-service unavailable");
        });

        CountDownLatch noticeFailed = new CountDownLatch(1);
        when(learningClient.getBizOwner(702L, LikeBizType.QA)).thenReturn(new BizOwnerDTO(99L, 0L, 0L));
        doAnswer(invocation -> {
            noticeFailed.countDown();
            throw new RuntimeException("message-service unavailable");
        }).when(messageClient).createInboxNotice(any(), any(), any(), any(), any(), any(), any());

        UserContext.setUser(66L);
        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            LikedRecordServiceRedisImpl service = new LikedRecordServiceRedisImpl(
                    streamBridge, redisTemplate, learningClient, messageClient, vtExecutor);

            LikeRecordFormDTO form1 = new LikeRecordFormDTO();
            form1.setBizId(701L);
            form1.setBizType(LikeBizType.QA);
            form1.setLiked(true);
            assertDoesNotThrow(() -> service.addLikeRecord(form1));
            assertTrue(ownerFailed.await(5, TimeUnit.SECONDS));

            LikeRecordFormDTO form2 = new LikeRecordFormDTO();
            form2.setBizId(702L);
            form2.setBizType(LikeBizType.QA);
            form2.setLiked(true);
            assertDoesNotThrow(() -> service.addLikeRecord(form2));
            assertTrue(noticeFailed.await(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @DisplayName("自己点赞自己的内容不发送站内信")
    void selfLikeDoesNotSendNotice() throws Exception {
        StreamBridge streamBridge = mock(StreamBridge.class);
        StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
        LearningGrpcClient learningClient = mock(LearningGrpcClient.class);
        MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

        when(redisTemplate.execute(any(RedisScript.class), anyList(), any(), any(), any(), any())).thenReturn(1L);
        CountDownLatch lookupDone = new CountDownLatch(1);
        when(learningClient.getBizOwner(703L, LikeBizType.NOTE)).thenAnswer(invocation -> {
            lookupDone.countDown();
            return new BizOwnerDTO(66L, 1001L, 2002L);
        });

        UserContext.setUser(66L);
        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            LikedRecordServiceRedisImpl service = new LikedRecordServiceRedisImpl(
                    streamBridge, redisTemplate, learningClient, messageClient, vtExecutor);

            LikeRecordFormDTO form = new LikeRecordFormDTO();
            form.setBizId(703L);
            form.setBizType(LikeBizType.NOTE);
            form.setLiked(true);
            service.addLikeRecord(form);

            assertTrue(lookupDone.await(5, TimeUnit.SECONDS));
            verify(messageClient, never()).createInboxNotice(any(), any(), any(), any(), any(), any(), any());
        }
    }
}
