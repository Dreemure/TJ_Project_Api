package com.tjxt.messageapi.Client;

import com.google.protobuf.Empty;
import com.tjxt.messageapi.proto.CreateInboxNoticeRequest;
import com.tjxt.messageapi.proto.MessageServiceGrpc;
import com.tjxt.tjcommon.Utils.UserContext;
import io.grpc.Status;
import io.grpc.StatusException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageGrpcClientAsyncTest {

    @AfterEach
    void cleanContext() {
        UserContext.removeUser();
        MDC.clear();
    }

    @Test
    @DisplayName("createInboxNoticeAsync 在虚拟线程异步投递并透传 UserContext 与 MDC，不阻塞调用线程")
    void dispatchesAsyncOnVirtualThreadWithContextPropagation() throws Exception {
        MessageServiceGrpc.MessageServiceBlockingV2Stub stub =
                mock(MessageServiceGrpc.MessageServiceBlockingV2Stub.class);

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicReference<Boolean> ranOnVirtualThread = new AtomicReference<>();
        AtomicReference<Long> seenUserId = new AtomicReference<>();
        AtomicReference<String> seenRequestId = new AtomicReference<>();

        when(stub.createInboxNotice(any(CreateInboxNoticeRequest.class))).thenAnswer(invocation -> {
            ranOnVirtualThread.set(Thread.currentThread().isVirtual());
            seenUserId.set(UserContext.getUser());
            seenRequestId.set(MDC.get("requestId"));
            entered.countDown();
            assertTrue(release.await(5, TimeUnit.SECONDS));
            return Empty.getDefaultInstance();
        });

        UserContext.setUser(520L);
        MDC.put("requestId", "msg-async-req-1");

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            MessageGrpcClient client = new MessageGrpcClient(stub, vtExecutor);

            CompletableFuture<Void> future = client.createInboxNoticeAsync(
                    10L, 1, "标题", "内容", 100L, "LEARNING", "200");

            // 异步立即返回，此时 stub 尚未放行
            assertTrue(entered.await(5, TimeUnit.SECONDS), "虚拟线程任务应已启动");
            assertFalse(future.isDone(), "下游未放行前异步 Future 不应已完成，证明调用线程未被阻塞");

            release.countDown();
            future.get(5, TimeUnit.SECONDS);

            assertEquals(Boolean.TRUE, ranOnVirtualThread.get());
            assertEquals(520L, seenUserId.get());
            assertEquals("msg-async-req-1", seenRequestId.get());

            ArgumentCaptor<CreateInboxNoticeRequest> captor = ArgumentCaptor.forClass(CreateInboxNoticeRequest.class);
            verify(stub).createInboxNotice(captor.capture());
            CreateInboxNoticeRequest req = captor.getValue();
            assertEquals(10L, req.getUserId());
            assertEquals(1, req.getType());
            assertEquals("标题", req.getTitle());
            assertEquals("内容", req.getContent());
            assertEquals(100L, req.getBizId());
            assertEquals("LEARNING", req.getBizType());
            assertEquals("200", req.getBizExt());
        }
    }

    @Test
    @DisplayName("下游抛出 gRPC 异常时 createInboxNoticeAsync 内部消化异常且不向外抛出")
    void swallowsDownstreamGrpcExceptionsSafely() throws Exception {
        MessageServiceGrpc.MessageServiceBlockingV2Stub stub =
                mock(MessageServiceGrpc.MessageServiceBlockingV2Stub.class);
        when(stub.createInboxNotice(any(CreateInboxNoticeRequest.class)))
                .thenThrow(new StatusException(Status.UNAVAILABLE.withDescription("message-service down")));

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            MessageGrpcClient client = new MessageGrpcClient(stub, vtExecutor);

            CompletableFuture<Void> future = assertDoesNotThrow(() ->
                    client.createInboxNoticeAsync(10L, 0, "通知", "内容", null, null, null));
            assertDoesNotThrow(() -> future.get(5, TimeUnit.SECONDS));
            verify(stub).createInboxNotice(any(CreateInboxNoticeRequest.class));
        }
    }

    @Test
    @DisplayName("单参构造器默认同步退回 Runnable::run 且保留调用方上下文")
    void singleArgConstructorRunsInlineAndPreservesContext() throws Exception {
        MessageServiceGrpc.MessageServiceBlockingV2Stub stub =
                mock(MessageServiceGrpc.MessageServiceBlockingV2Stub.class);
        when(stub.createInboxNotice(any(CreateInboxNoticeRequest.class)))
                .thenReturn(Empty.getDefaultInstance());

        UserContext.setUser(300L);
        MDC.put("requestId", "inline-req");

        MessageGrpcClient client = new MessageGrpcClient(stub);
        CompletableFuture<Void> future = client.createInboxNoticeAsync(
                99L, 2, "回答通知", "有人回答了你的问题", 88L, "QA", null);

        assertTrue(future.isDone());
        verify(stub).createInboxNotice(any(CreateInboxNoticeRequest.class));
        assertEquals(300L, UserContext.getUser());
        assertEquals("inline-req", MDC.get("requestId"));
    }
}
