package com.tjxt.tjgateway.Auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Mono;

import static com.tjxt.tjcommon.Constants.AuthConstants.AUTH_ADMIN_SESSION_KEY_PREFIX;

/**
 * 管理端服务端会话校验。
 *
 * <p>只有携带 {@code loginScope=admin} 的新 token 会走到这里。门户 token 仍按纯 JWT
 * 无状态校验，因此管理端会话能力的引入不会改变前台登录链路。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminSessionVerifier {

    private final ReactiveStringRedisTemplate redisTemplate;

    public Mono<Boolean> isActive(String sessionId) {
        if (!StringUtils.hasText(sessionId)) {
            return Mono.just(false);
        }
        return redisTemplate.hasKey(AUTH_ADMIN_SESSION_KEY_PREFIX + sessionId)
                .onErrorResume(error -> {
                    // 会话存储不可用时 fail-closed；不能把已撤销的管理员会话重新放行。
                    log.error("管理端会话校验失败，sessionId={}", sessionId, error);
                    return Mono.just(false);
                });
    }
}
