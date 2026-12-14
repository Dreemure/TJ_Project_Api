package com.tjxt.tjcommon.Utils;

import org.slf4j.MDC;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * 提交任务时捕获 MDC 和已注册的 ThreadLocal，在目标线程恢复并清理。
 * <p>其他上下文通过 register 注册；快照不宜长期持有。
 */
public final class ThreadContextSnapshot {

    /** 已注册的业务 ThreadLocal 访问器（CopyOnWrite：注册很少、读取频繁且可能并发） */
    private static final CopyOnWriteArrayList<ThreadLocalAccessor> ACCESSORS = new CopyOnWriteArrayList<>();

    static {
        // tj-common 自带的用户上下文默认纳入传递范围（只传 userId，不含凭据）
        register(UserContext.ACCESSOR);
    }

    /** 一次捕获得到的「访问器 + 值」 */
    private record Captured(ThreadLocalAccessor accessor, Object value) {
    }

    private final Map<String, String> mdc;
    private final List<Captured> captured;

    private ThreadContextSnapshot(Map<String, String> mdc, List<Captured> captured) {
        this.mdc = mdc;
        this.captured = captured;
    }

    /**
     * 注册一个业务 ThreadLocal 访问器（幂等）。
     * <p>建议在 ThreadLocal 所属类的静态代码块中调用，避免业务侧忘记注册。
     *
     * @param accessor 访问器，通常由 {@link ThreadLocalAccessor#of(ThreadLocal)} 创建
     */
    public static void register(ThreadLocalAccessor accessor) {
        Objects.requireNonNull(accessor, "accessor must not be null");
        ACCESSORS.addIfAbsent(accessor);
    }

    /**
     * 捕获当前线程的上下文快照。
     *
     * @return 快照，可在任意线程 restore()
     */
    public static ThreadContextSnapshot capture() {
        List<ThreadLocalAccessor> accessors = ACCESSORS;
        List<Captured> captured = new ArrayList<>(accessors.size());
        for (ThreadLocalAccessor accessor : accessors) {
            captured.add(new Captured(accessor, accessor.capture()));
        }
        return new ThreadContextSnapshot(MDC.getCopyOfContextMap(), captured);
    }

    /** 把快照恢复到当前线程（覆盖当前值） */
    public void restore() {
        if (mdc == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(mdc);
        }
        for (Captured entry : captured) {
            entry.accessor().restore(entry.value());
        }
    }

    /** 清理当前线程中快照涉及的上下文（应在 finally 中调用，避免污染复用线程） */
    public void clear() {
        MDC.clear();
        for (Captured entry : captured) {
            entry.accessor().clear();
        }
    }

    /**
     * 包装 Runnable：在目标线程恢复提交时的上下文，执行完恢复目标线程原有上下文。
     * <p>新虚拟线程执行前无上下文，恢复后仍为空；同线程执行器（如 {@code Runnable::run}）
     * 执行后则完整保留调用方线程的上下文，避免被意外清空。
     *
     * @param runnable 原始任务
     * @return 带上下文的任务
     */
    public static Runnable wrap(Runnable runnable) {
        Objects.requireNonNull(runnable, "runnable must not be null");
        ThreadContextSnapshot snapshot = capture();
        return () -> {
            ThreadContextSnapshot previous = capture();
            snapshot.restore();
            try {
                runnable.run();
            } finally {
                previous.restore();
            }
        };
    }

    /**
     * 包装 Callable：在目标线程恢复提交时的上下文，执行完恢复目标线程原有上下文。
     *
     * @param callable 原始任务
     * @param <T>      返回值类型
     * @return 带上下文的任务
     */
    public static <T> Callable<T> wrap(Callable<T> callable) {
        Objects.requireNonNull(callable, "callable must not be null");
        ThreadContextSnapshot snapshot = capture();
        return () -> {
            ThreadContextSnapshot previous = capture();
            snapshot.restore();
            try {
                return callable.call();
            } finally {
                previous.restore();
            }
        };
    }

    /**
     * 包装 Supplier：在目标线程恢复提交时的上下文，执行完恢复目标线程原有上下文。
     *
     * @param supplier 原始任务
     * @param <T>      返回值类型
     * @return 带上下文的任务
     */
    public static <T> Supplier<T> wrap(Supplier<T> supplier) {
        Objects.requireNonNull(supplier, "supplier must not be null");
        ThreadContextSnapshot snapshot = capture();
        return () -> {
            ThreadContextSnapshot previous = capture();
            snapshot.restore();
            try {
                return supplier.get();
            } finally {
                previous.restore();
            }
        };
    }
}
