package com.tjxt.tjcommon.Utils;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsyncTasksTest {

    @AfterEach
    void cleanContext() {
        UserContext.removeUser();
        MDC.clear();
    }

    @Test
    @DisplayName("虚拟线程执行任务时透传 UserContext 与 MDC，且在目标线程完成后清理")
    void propagatesUserContextAndMdcToVirtualThread() throws Exception {
        UserContext.setUser(10086L);
        MDC.put("requestId", "req-vt-1");

        AtomicReference<Boolean> isVirtual = new AtomicReference<>();
        AtomicReference<Long> seenUser = new AtomicReference<>();
        AtomicReference<String> seenRequestId = new AtomicReference<>();

        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<String> future = AsyncTasks.supplyAsync(() -> {
                isVirtual.set(Thread.currentThread().isVirtual());
                seenUser.set(UserContext.getUser());
                seenRequestId.set(MDC.get("requestId"));
                return "ok";
            }, vtExecutor);

            assertEquals("ok", AsyncTasks.await(future));
            assertEquals(Boolean.TRUE, isVirtual.get());
            assertEquals(10086L, seenUser.get());
            assertEquals("req-vt-1", seenRequestId.get());
        }

        // 调用方线程上下文未被破坏
        assertEquals(10086L, UserContext.getUser());
        assertEquals("req-vt-1", MDC.get("requestId"));
    }

    @Test
    @DisplayName("复用线程池执行完后恢复目标线程原有上下文，避免污染或泄露")
    void restoresPreviousContextOnReusedThread() throws Exception {
        try (ExecutorService single = Executors.newSingleThreadExecutor()) {
            // 先在工作线程写入原有上下文
            single.submit(() -> {
                UserContext.setUser(999L);
                MDC.put("requestId", "worker-original");
            }).get(5, TimeUnit.SECONDS);

            UserContext.setUser(2001L);
            MDC.put("requestId", "caller-req");

            String result = AsyncTasks.await(AsyncTasks.supplyAsync(() -> {
                assertEquals(2001L, UserContext.getUser());
                assertEquals("caller-req", MDC.get("requestId"));
                return "done";
            }, single));
            assertEquals("done", result);

            // 验证工作线程原有上下文被准确还原
            Long afterUser = single.submit(UserContext::getUser).get(5, TimeUnit.SECONDS);
            String afterReq = single.submit(() -> MDC.get("requestId")).get(5, TimeUnit.SECONDS);
            assertEquals(999L, afterUser);
            assertEquals("worker-original", afterReq);

            single.submit(() -> {
                UserContext.removeUser();
                MDC.clear();
            }).get(5, TimeUnit.SECONDS);
        }
    }

    @Test
    @DisplayName("同线程执行器（Runnable::run 或 null）执行后不清空也不污染调用方上下文")
    void sameThreadExecutorPreservesCallerContext() {
        UserContext.setUser(77L);
        MDC.put("requestId", "same-thread-req");

        CompletableFuture<Long> f1 = AsyncTasks.supplyAsync(() -> {
            assertEquals(77L, UserContext.getUser());
            assertEquals("same-thread-req", MDC.get("requestId"));
            // 模拟任务内部临时修改上下文
            UserContext.setUser(888L);
            MDC.put("requestId", "mutated");
            MDC.put("extra", "temp");
            return 42L;
        }, Runnable::run);

        assertEquals(42L, AsyncTasks.await(f1));
        assertEquals(77L, UserContext.getUser());
        assertEquals("same-thread-req", MDC.get("requestId"));
        assertNull(MDC.get("extra"));

        // executor == null 同样退回 Runnable::run 且保留上下文
        CompletableFuture<Void> f2 = AsyncTasks.runAsync(() -> {
            assertEquals(77L, UserContext.getUser());
            assertEquals("same-thread-req", MDC.get("requestId"));
            UserContext.removeUser();
            MDC.clear();
        }, null);

        AsyncTasks.await(f2);
        assertEquals(77L, UserContext.getUser());
        assertEquals("same-thread-req", MDC.get("requestId"));
    }

    @Test
    @DisplayName("await / awaitAll 解包 CompletionException 透传原始业务异常并包装受检异常")
    void awaitUnwrapsBusinessAndCheckedExceptions() {
        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            CompletableFuture<String> failedRuntime = AsyncTasks.supplyAsync(() -> {
                throw new BadRequestException("参数非法");
            }, vtExecutor);

            BadRequestException ex = assertThrows(BadRequestException.class, () -> AsyncTasks.await(failedRuntime));
            assertEquals("参数非法", ex.getMessage());

            CompletableFuture<String> ok = AsyncTasks.supplyAsync(() -> "ok", vtExecutor);
            CompletableFuture<String> failedAll = AsyncTasks.supplyAsync(() -> {
                throw new BadRequestException("扇出失败");
            }, vtExecutor);

            BadRequestException exAll = assertThrows(BadRequestException.class,
                    () -> AsyncTasks.awaitAll(ok, failedAll));
            assertEquals("扇出失败", exAll.getMessage());
        }

        CompletableFuture<String> checkedFailed = new CompletableFuture<>();
        checkedFailed.completeExceptionally(new IOException("io-boom"));
        RuntimeException wrapped = assertThrows(RuntimeException.class, () -> AsyncTasks.await(checkedFailed));
        assertInstanceOf(IOException.class, wrapped.getCause());
        assertEquals("io-boom", wrapped.getCause().getMessage());
    }

    @Test
    @DisplayName("并行扇出在虚拟线程上真实并发执行并显著快于串行")
    void parallelFanOutRunsConcurrently() {
        try (ExecutorService vtExecutor = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch allStarted = new CountDownLatch(3);
            long startNanos = System.nanoTime();

            CompletableFuture<Integer> f1 = AsyncTasks.supplyAsync(() -> sleepAndReturn(allStarted, 1), vtExecutor);
            CompletableFuture<Integer> f2 = AsyncTasks.supplyAsync(() -> sleepAndReturn(allStarted, 2), vtExecutor);
            CompletableFuture<Integer> f3 = AsyncTasks.supplyAsync(() -> sleepAndReturn(allStarted, 3), vtExecutor);

            AsyncTasks.awaitAll(f1, f2, f3);
            long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

            assertEquals(6, AsyncTasks.await(f1) + AsyncTasks.await(f2) + AsyncTasks.await(f3));
            // 3 个任务各阻塞 150ms 且依赖 CountDownLatch(3) 同步启动：串行不可能过 latch，且总耗时应远小于 450ms
            assertTrue(elapsedMs < 400, "并行扇出耗时过长，未达到并发效果：" + elapsedMs + "ms");
        }
    }

    private static int sleepAndReturn(CountDownLatch allStarted, int value) {
        allStarted.countDown();
        try {
            assertTrue(allStarted.await(3, TimeUnit.SECONDS), "3 个并发任务未在超时内同时启动");
            Thread.sleep(150);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
        return value;
    }
}
