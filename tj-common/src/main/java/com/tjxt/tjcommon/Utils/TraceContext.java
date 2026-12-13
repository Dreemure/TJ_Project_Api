package com.tjxt.tjcommon.Utils;

import org.slf4j.MDC;

import java.util.concurrent.ThreadLocalRandom;

import static com.tjxt.tjcommon.Constants.Constant.TRACE_ID;

/**
 * 链路追踪上下文（MDC key 固定为 traceId）。
 * 职责：校验/生成链路追踪ID，并读写当前线程 MDC 中的 traceId。
 * 说明：
 *   - 与 {@link RequestIdUtil} 并存：requestId 是历史链路（R&lt;T&gt;.requestId、gRPC 元数据、MQ 消息头都在用），
 *     traceId 是新链路，键名对应日志 pattern 的 %X{traceId}，两者取值一致。
 *   - 合法值：8–64 位 [A-Za-z0-9_-]；非法值一律重新生成，避免外部塞入换行符/占位符污染日志。
 *   - 只操作 traceId 一个 key，不清空整个 MDC。
 */
public final class TraceContext {

    private static final int MIN_LENGTH = 8;
    private static final int MAX_LENGTH = 64;

    private TraceContext() {
    }

    /**
     * 取当前线程的 traceId。
     * @return 没有则返回 null
     */
    public static String current() {
        return MDC.get(TRACE_ID);
    }

    /**
     * 是否为合法链路ID：长度 8–64 且只含 [A-Za-z0-9_-]。
     * @param candidate 待校验的值
     * @return 合法返回 true
     */
    public static boolean isValid(String candidate) {
        if (candidate == null) return false;
        int length = candidate.length();
        if (length < MIN_LENGTH || length > MAX_LENGTH) return false;
        for (int i = 0; i < length; i++) {
            char c = candidate.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_';
            if (!allowed) return false;
        }
        return true;
    }

    /**
     * 生成 16 位十六进制链路ID。
     * @return 16 位 hex（小写，含前导 0）
     */
    public static String generate() {
        return String.format("%016x", ThreadLocalRandom.current().nextLong());
    }

    /**
     * 合法则沿用，否则生成新值。
     * @param candidate 上游传来的候选值
     * @return 最终使用的 traceId
     */
    public static String resolve(String candidate) {
        return isValid(candidate) ? candidate : generate();
    }

    /**
     * 写入 MDC；非法值直接忽略（不覆盖已有值）。
     * @param traceId 待写入的值
     * @return 写入成功返回 true
     */
    public static boolean set(String traceId) {
        if (!isValid(traceId)) return false;
        MDC.put(TRACE_ID, traceId);
        return true;
    }

    /**
     * 移除 MDC 中的 traceId，保留其他 key。
     */
    public static void clear() {
        MDC.remove(TRACE_ID);
    }
}
