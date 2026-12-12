package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 续期票据消费与重放标记测试。
 *
 * @author Dream
 */
class JwtIssuerReuseTest {

    private final StringRedisTemplate redisTemplate = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> valueOperations = mock(ValueOperations.class);
    private JwtIssuer issuer;

    @BeforeEach
    void setUp() {
        issuer = new JwtIssuer(mock(AuthProperties.class), mock(RsaKeyLoader.class), redisTemplate);
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void firstConsumeMarksTicket() {
        when(redisTemplate.delete(AuthConstants.JWT_REDIS_KEY_PREFIX + "abc")).thenReturn(true);

        assertTrue(issuer.consumeRefreshTicket(ticket()));

        verify(valueOperations).set(
                AuthConstants.JWT_CONSUMED_KEY_PREFIX + "abc", "1", Duration.ofSeconds(30));
    }

    @Test
    void secondConsumeFailsButMarkerRemains() {
        when(redisTemplate.delete(AuthConstants.JWT_REDIS_KEY_PREFIX + "abc")).thenReturn(false);
        when(redisTemplate.hasKey(AuthConstants.JWT_CONSUMED_KEY_PREFIX + "abc")).thenReturn(true);

        assertFalse(issuer.consumeRefreshTicket(ticket()));
        assertTrue(issuer.wasConsumedRecently(ticket()));
    }

    @Test
    void expiredTicketIsNotTreatedAsReuse() {
        when(redisTemplate.delete(AuthConstants.JWT_REDIS_KEY_PREFIX + "abc")).thenReturn(false);
        when(redisTemplate.hasKey(AuthConstants.JWT_CONSUMED_KEY_PREFIX + "abc")).thenReturn(false);

        assertFalse(issuer.wasConsumedRecently(ticket()));
    }

    @Test
    void cacheRefreshResultStoresPair() {
        issuer.cacheRefreshResult("abc", "a", "r", -1);

        verify(valueOperations).set(
                AuthConstants.JWT_REFRESH_RESULT_KEY_PREFIX + "abc", "a|r|-1", Duration.ofSeconds(30));
    }

    @Test
    void readRefreshResultParsesPair() {
        when(valueOperations.get(AuthConstants.JWT_REFRESH_RESULT_KEY_PREFIX + "abc")).thenReturn("a|r|1800");

        var result = issuer.readRefreshResult("abc");

        assertEquals("a", result.accessToken());
        assertEquals("r", result.refreshToken());
        assertEquals(1800, result.maxAge());
    }

    @Test
    void readRefreshResultReturnsNullWhenMissing() {
        when(valueOperations.get(anyString())).thenReturn(null);

        assertNull(issuer.readRefreshResult("abc"));
    }

    private static JwtIssuer.RefreshTicket ticket() {
        return new JwtIssuer.RefreshTicket("abc", new LoginUserDTO());
    }
}
