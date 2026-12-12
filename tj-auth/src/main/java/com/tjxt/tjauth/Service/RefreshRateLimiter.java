package com.tjxt.tjauth.Service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 刷新端点限流计数器：Redis 固定窗口，Redis 异常时放行。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshRateLimiter {

    private static final String SCRIPT =
            "local c = redis.call('INCR', KEYS[1]) " +
            "if c == 1 then redis.call('PEXPIRE', KEYS[1], ARGV[1]) end " +
            "return c";

    private static final DefaultRedisScript<Long> LUA =
            new DefaultRedisScript<>(SCRIPT, Long.class);

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 记录一次访问并判断是否超限。
     *
     * @param key           计数器键
     * @param limit         窗口内允许次数
     * @param windowSeconds 窗口秒数
     * @return 未超限 true；超限 false；Redis 异常 true
     */
    public boolean allow(String key, int limit, long windowSeconds) {
        try {
            Long count = stringRedisTemplate.execute(LUA, List.of(key), String.valueOf(windowSeconds * 1000));
            return count == null || count <= limit;
        } catch (RuntimeException e) {
            log.warn("刷新限流计数失败，按放行处理: {}", e.getMessage());
            return true;
        }
    }
}
