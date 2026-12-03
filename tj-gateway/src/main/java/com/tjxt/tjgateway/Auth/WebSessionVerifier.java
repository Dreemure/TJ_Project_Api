package com.tjxt.tjgateway.Auth;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import java.util.List;

import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_ADMIN_SESSION_KEY_PREFIX;
import static com.tjxt.tjcommon.Constants.AuthConstants.ACCOUNT_SESSIONS_REVOKED_AT;

/**
 * 校验 Web 会话存在且晚于最近一次账号安全变更。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WebSessionVerifier {

    private final ReactiveStringRedisTemplate redisTemplate;

    /**
     * 校验网页端登录会话是否仍有效。
     *
     * @param user 调用方传入的登录用户数据
     * @return 会话仍有效时为 {@code true}
     */
    public Mono<Boolean> isActive(LoginUserDTO user) {
        if (!StringUtils.hasText(user.getSessionId()) || user.getAuthenticatedAt() == null) {
            return Mono.just(false);
        }
        List<String> keys = List.of(
                AUTH_ADMIN_SESSION_KEY_PREFIX + user.getSessionId(),
                ACCOUNT_SESSIONS_REVOKED_AT + user.getUserId());
        return redisTemplate.opsForValue().multiGet(keys)
                .map(values -> {
                    String revokedAt = values.get(1);
                    return values.getFirst() != null
                            && (revokedAt == null || user.getAuthenticatedAt() > Long.parseLong(revokedAt));
                })
                .onErrorResume(error -> {
                    log.error("Web 会话校验失败，userId={}", user.getUserId(), error);
                    return Mono.just(false);
                });
    }
}
