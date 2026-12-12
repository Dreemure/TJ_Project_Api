package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjcommon.Exceptions.TooManyRequestsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LoginAttemptGuardTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private LoginAttemptGuard guard;

    @BeforeEach
    void setUp() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        guard = new LoginAttemptGuard(redisTemplate, new AuthProperties());
    }

    @Test
    void passesWhenFailuresBelowLimit() {
        when(valueOperations.get(anyString())).thenReturn("4");
        assertDoesNotThrow(() -> guard.check("13800010001"));
    }

    @Test
    void rejectsWhenFailuresReachLimit() {
        when(valueOperations.get(anyString())).thenReturn("5");
        TooManyRequestsException exception = assertThrows(TooManyRequestsException.class,
                () -> guard.check("13800010001"));
        assertEquals(429, exception.getStatus());
    }

    @Test
    void recordFailureStartsWindowOnFirstFailure() {
        when(valueOperations.increment(anyString())).thenReturn(1L);
        guard.recordFailure("13800010001");
        verify(redisTemplate).expire(anyString(), eq(300L), eq(TimeUnit.SECONDS));
    }

    @Test
    void successClearsCounter() {
        guard.clear("13800010001");
        verify(redisTemplate).delete(anyString());
    }

    @Test
    void failsOpenWhenRedisUnavailable() {
        when(valueOperations.get(anyString())).thenThrow(new RuntimeException("redis down"));
        assertDoesNotThrow(() -> guard.check("13800010001"));
    }
}
