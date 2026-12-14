package com.tjxt.tjcommon.Utils;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

/**
 * 基于虚拟线程与 {@link ThreadContextSnapshot} 的异步任务与并行扇出工具。
 *
 * <p>核心能力：</p>
 * <ul>
 *   <li>提交任务时自动捕获并透传调用方线程的 {@link UserContext} 与 MDC 上下文；</li>
 *   <li>当 {@code executor} 为 {@code null} 时退化为当前线程同步执行（便于单测与兜底）；</li>
 *   <li>等待结果时自动解包 {@link CompletionException}，还原原始业务 {@link RuntimeException}，
 *       避免上层全局异常处理或业务 {@code catch} 被外层包装异常破坏。</li>
 * </ul>
 */
public final class AsyncTasks {

    private AsyncTasks() {
    }

    /**
     * 提交有返回值的异步任务，自动透传当前线程上下文。
     *
     * @param task     任务逻辑，不可为 null
     * @param executor 执行器；为 null 时退回调用线程同步执行（{@code Runnable::run}）
     * @param <T>      返回值类型
     * @return 异步结果 Future
     */
    public static <T> CompletableFuture<T> supplyAsync(Supplier<T> task, Executor executor) {
        Objects.requireNonNull(task, "task must not be null");
        Executor target = executor != null ? executor : Runnable::run;
        return CompletableFuture.supplyAsync(ThreadContextSnapshot.wrap(task), target);
    }

    /**
     * 提交无返回值的异步任务，自动透传当前线程上下文。
     *
     * @param task     任务逻辑，不可为 null
     * @param executor 执行器；为 null 时退回调用线程同步执行（{@code Runnable::run}）
     * @return 异步结果 Future
     */
    public static CompletableFuture<Void> runAsync(Runnable task, Executor executor) {
        Objects.requireNonNull(task, "task must not be null");
        Executor target = executor != null ? executor : Runnable::run;
        return CompletableFuture.runAsync(ThreadContextSnapshot.wrap(task), target);
    }

    /**
     * 阻塞等待单个 Future 完成并返回结果，解包 {@link CompletionException}。
     *
     * @param future 目标 Future，不可为 null
     * @param <T>    返回值类型
     * @return Future 的计算结果
     */
    public static <T> T await(CompletableFuture<T> future) {
        Objects.requireNonNull(future, "future must not be null");
        try {
            return future.join();
        } catch (CompletionException e) {
            throw unwrap(e);
        }
    }

    /**
     * 阻塞等待所有 Future 完成；若任一 Future 异常结束，解包并抛出原始异常。
     *
     * @param futures 待等待的 Future 列表
     */
    public static void awaitAll(CompletableFuture<?>... futures) {
        if (futures == null || futures.length == 0) {
            return;
        }
        try {
            CompletableFuture.allOf(futures).join();
        } catch (CompletionException e) {
            throw unwrap(e);
        }
    }

    private static RuntimeException unwrap(CompletionException e) {
        Throwable cause = e.getCause();
        while (cause instanceof CompletionException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        return cause != null ? new RuntimeException(cause) : e;
    }
}
