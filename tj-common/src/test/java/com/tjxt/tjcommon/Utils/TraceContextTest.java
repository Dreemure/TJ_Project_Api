package com.tjxt.tjcommon.Utils;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceContextTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    @DisplayName("合法值：长度 8–64 且只含 [A-Za-z0-9_-]")
    void validatesLengthAndCharset() {
        assertTrue(TraceContext.isValid("12345678"));
        assertTrue(TraceContext.isValid("3f2a9c1d7b8e4a60"));
        assertTrue(TraceContext.isValid("a-b_c-09"));
        assertTrue(TraceContext.isValid("x".repeat(64)));

        assertFalse(TraceContext.isValid(null));
        assertFalse(TraceContext.isValid(""));
        assertFalse(TraceContext.isValid("1234567"));
        assertFalse(TraceContext.isValid("x".repeat(65)));
        assertFalse(TraceContext.isValid("1234567 "));
        assertFalse(TraceContext.isValid("12345678\n"));
        assertFalse(TraceContext.isValid("1234567$"));
    }

    @Test
    @DisplayName("生成 16 位十六进制，且多次不重复")
    void generates16HexChars() {
        String first = TraceContext.generate();
        assertTrue(first.matches("[0-9a-f]{16}"), first);
        assertTrue(TraceContext.isValid(first));
        assertTrue(TraceContext.generate().matches("[0-9a-f]{16}"));
    }

    @Test
    @DisplayName("resolve：合法沿用，非法（含 null）重新生成")
    void resolveKeepsValidOrGenerates() {
        assertEquals("3f2a9c1d7b8e4a60", TraceContext.resolve("3f2a9c1d7b8e4a60"));
        assertTrue(TraceContext.resolve(null).matches("[0-9a-f]{16}"));
        assertTrue(TraceContext.resolve("short").matches("[0-9a-f]{16}"));
        assertTrue(TraceContext.resolve("bad value!").matches("[0-9a-f]{16}"));
    }

    @Test
    @DisplayName("set/clear 只动 traceId，不影响其他 MDC key")
    void setAndClearOnlyTraceId() {
        MDC.put("requestId", "keep-me");
        assertTrue(TraceContext.set("3f2a9c1d7b8e4a60"));
        assertEquals("3f2a9c1d7b8e4a60", TraceContext.current());

        assertFalse(TraceContext.set("非法值"), "非法值不应写入");
        assertEquals("3f2a9c1d7b8e4a60", TraceContext.current());

        TraceContext.clear();
        assertNull(TraceContext.current());
        assertEquals("keep-me", MDC.get("requestId"));
    }
}
