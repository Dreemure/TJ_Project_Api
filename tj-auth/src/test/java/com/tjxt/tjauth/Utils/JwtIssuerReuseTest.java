package com.tjxt.tjauth.Utils;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjauth.Constants.AuthConstants;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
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

    private static JwtIssuer.RefreshTicket ticket() {
        return new JwtIssuer.RefreshTicket("abc", new LoginUserDTO());
    }
}
