package com.tjxt.tjgateway.Auth;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * jtiTtl 纯计算测试（不启动 Spring、不连 Redis）：
 * TTL 必须覆盖到 iat + 时间窗，且至少 1 秒（0/负数在 Redis 侧是"立即过期"与"报错"）。
 */
class DpopFilterJtiTtlTest {

    private static final long WINDOW = 300L;
    private static final long NOW = 1_700_000_000L;

    @Test
    @DisplayName("时间完全同步：TTL = 整个窗口")
    void accurateClockKeepsWholeWindow() {
        assertThat(DpopFilter.jtiTtl(NOW, NOW, WINDOW)).isEqualTo(Duration.ofSeconds(WINDOW));
    }

    @Test
    @DisplayName("客户端时钟正好快一个窗口：iat 是未来时间，TTL = 2 个窗口")
    void fastClockAtWindowBoundaryKeepsDoubleWindow() {
        long iat = NOW + WINDOW;
        assertThat(DpopFilter.jtiTtl(NOW, iat, WINDOW)).isEqualTo(Duration.ofSeconds(WINDOW * 2));
    }

    @Test
    @DisplayName("客户端时钟快 60 秒：iat 更晚，TTL 相应变长")
    void fastClockExtendsTtl() {
        long iat = NOW + 60;
        assertThat(DpopFilter.jtiTtl(NOW, iat, WINDOW)).isEqualTo(Duration.ofSeconds(360));
    }

    @Test
    @DisplayName("客户端时钟正好慢一个窗口：iat 是旧时间，TTL 取 1 秒下限（不能是 0）")
    void slowClockAtWindowBoundaryClampsToOneSecond() {
        long iat = NOW - WINDOW;
        assertThat(DpopFilter.jtiTtl(NOW, iat, WINDOW)).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    @DisplayName("客户端时钟慢超过一个窗口：TTL 仍为 1 秒，不出现负数")
    void slowClockBeyondWindowClampsToOneSecond() {
        long iat = NOW - WINDOW - 100;
        assertThat(DpopFilter.jtiTtl(NOW, iat, WINDOW)).isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    @DisplayName("窗口内任意偏差：TTL 恒 >= 1 且覆盖到 iat + 窗口")
    void ttlAlwaysCoversWindowAndStaysPositive() {
        for (long delta = -WINDOW; delta <= WINDOW; delta++) {
            long iat = NOW + delta;
            Duration ttl = DpopFilter.jtiTtl(NOW, iat, WINDOW);
            assertThat(ttl).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
            assertThat(NOW + ttl.getSeconds()).isGreaterThanOrEqualTo(iat + WINDOW);
        }
    }
}
