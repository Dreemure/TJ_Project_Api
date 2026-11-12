package com.tjxt.tjgateway.Auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * nonce 防重放 TTL 的边界测试。
 *
 * <p>背景：时间窗判定是 {@code |now - ts| <= window}（两侧各放宽 window），而 TTL 原本固定取 window
 * 且从**收到时刻**起算。客户端时钟快 window 秒时（仍被允许），nonce key 会在该请求自己的时间戳
 * 那一刻就过期，于是被截获的请求能在 {@code [t0+window, t0+2*window]} 内重放成功。
 *
 * <p>这里不依赖 Redis：{@link RequestSignFilter#nonceTtl} 是纯计算，直接把边界钉住。
 */
class RequestSignFilterNonceTtlTest {

    /** 与 tj.sign.timestamp-window-seconds 默认值一致 */
    private static final long WINDOW = 300L;

    /** 任意一个"当前时刻"（秒） */
    private static final long NOW = 1_700_000_000L;

    @Test
    @DisplayName("客户端时钟准确：TTL 就是一个时间窗（与改动前一致，保证是纯粹的修复而非行为变更）")
    void clockAccurate() {
        assertEquals(Duration.ofSeconds(WINDOW), RequestSignFilter.nonceTtl(NOW, NOW, WINDOW));
    }

    @Test
    @DisplayName("客户端时钟快 window 秒（边界内、仍会放行）：TTL 必须是 2×window，而不是 window")
    void clientClockFastAtBoundary() {
        long ts = NOW + WINDOW;
        // 修复前这里是 300s：key 在 ts 那一刻（= NOW+300）就没了，
        // 而该请求直到 ts+window（= NOW+600）都算合法 → 中间 300s 可重放。
        assertEquals(Duration.ofSeconds(2 * WINDOW), RequestSignFilter.nonceTtl(NOW, ts, WINDOW));
    }

    @Test
    @DisplayName("客户端时钟快 60 秒：TTL = window + 60，恰好覆盖到该请求自身失效的时刻")
    void clientClockFastByOneMinute() {
        assertEquals(Duration.ofSeconds(WINDOW + 60), RequestSignFilter.nonceTtl(NOW, NOW + 60, WINDOW));
    }

    @Test
    @DisplayName("客户端时钟慢 window 秒（边界内、仍会放行）：算出来是 0，必须 clamp 到 1s")
    void clientClockSlowAtBoundary() {
        long ts = NOW - WINDOW;
        // SET ... EX 0 在 Redis 里是"立即过期"（等于没做防重放）；负数直接报错让验签链路 500。
        assertEquals(Duration.ofSeconds(1), RequestSignFilter.nonceTtl(NOW, ts, WINDOW));
    }

    @Test
    @DisplayName("慢 100 秒：TTL 自然变短（不浪费 Redis 内存），但仍是正数")
    void clientClockSlow() {
        assertEquals(Duration.ofSeconds(WINDOW - 100), RequestSignFilter.nonceTtl(NOW, NOW - 100, WINDOW));
    }

    @Test
    @DisplayName("所有能通过时间窗检查的请求：TTL ≥ 1s，且 key 的过期时刻不早于该请求自身失效的时刻")
    void invariantOverWholeAcceptedRange() {
        for (long delta = -WINDOW; delta <= WINDOW; delta++) {
            long ts = NOW + delta;
            Duration ttl = RequestSignFilter.nonceTtl(NOW, ts, WINDOW);

            assertTrue(ttl.getSeconds() >= 1,
                    "Δ=" + delta + " 时 TTL=" + ttl + " 会触发 Redis 报错/立即过期");
            assertTrue(NOW + ttl.getSeconds() >= ts + WINDOW,
                    "Δ=" + delta + " 时 key 在该请求仍合法（ts+window=" + (ts + WINDOW)
                            + "）之前就过期了，留下重放窗口");
        }
    }
}
