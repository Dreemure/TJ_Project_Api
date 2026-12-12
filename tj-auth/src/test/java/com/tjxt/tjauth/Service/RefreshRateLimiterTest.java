package com.tjxt.tjauth.Service;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class RefreshRateLimiterTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    private final RefreshRateLimiter limiter = new RefreshRateLimiter(redisTemplate);

    @Test
    void allowsUntilLimit() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(3L);
        assertTrue(limiter.allow("k", 5, 60));
    }

    @Test
    void rejectsWhenOverLimit() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString())).thenReturn(6L);
        assertFalse(limiter.allow("k", 5, 60));
    }

    @Test
    void allowsWhenRedisFails() {
        when(redisTemplate.execute(any(RedisScript.class), anyList(), anyString()))
                .thenThrow(new RuntimeException("redis down"));
        assertTrue(limiter.allow("k", 5, 60));
    }
}
