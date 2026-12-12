package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.AuthProperties;
import com.tjxt.tjcommon.Exceptions.TooManyRequestsException;
import com.tjxt.tjcommon.Security.SecurityAudit;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * 登录失败锁定：同一账号在窗口内失败达到阈值后临时拒绝登录。
 * <p>Redis 不可用时放行，避免限流器变成可用性单点；计数键只存账号哈希。</p>
 * <p>{@code login_locked} 的唯一输出点：认证监听器只记 {@code login_failed}，锁定请求在认证前返回，两者不会重复。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LoginAttemptGuard {

    private static final String KEY_PREFIX = "tj:auth:rl:login:acct:";

    private final StringRedisTemplate stringRedisTemplate;
    private final AuthProperties authProperties;

    /**
     * 登录前检查：失败次数达到阈值直接抛 429。
     *
     * @param account 账号（手机号）
     */
    public void check(String account) {
        if (!enabled() || !StringUtils.hasText(account)) {
            return;
        }
        Integer failures = readFailures(account);
        if (failures != null && failures >= authProperties.getLoginLimit().getFailLimit()) {
            SecurityAudit.loginLocked(account, failures);
            throw new TooManyRequestsException("登录失败次数过多，请稍后再试");
        }
    }

    /**
     * 记录一次登录失败，首次失败时设置窗口过期。
     *
     * @param account 账号（手机号）
     */
    public void recordFailure(String account) {
        if (!enabled() || !StringUtils.hasText(account)) {
            return;
        }
        try {
            Long count = stringRedisTemplate.opsForValue().increment(key(account));
            if (count != null && count == 1L) {
                stringRedisTemplate.expire(key(account),
                        authProperties.getLoginLimit().getFailWindowSeconds(), TimeUnit.SECONDS);
            }
        } catch (RuntimeException e) {
            log.warn("登录失败计数写入失败: {}", e.getMessage());
        }
    }

    /**
     * 登录成功后清除失败计数。
     *
     * @param account 账号（手机号）
     */
    public void clear(String account) {
        if (!StringUtils.hasText(account)) {
            return;
        }
        try {
            stringRedisTemplate.delete(key(account));
        } catch (RuntimeException e) {
            log.warn("登录失败计数清除失败: {}", e.getMessage());
        }
    }

    /** 读取当前失败次数；读失败返回 null，按未锁定处理。 */
    private Integer readFailures(String account) {
        try {
            String value = stringRedisTemplate.opsForValue().get(key(account));
            return value == null ? null : Integer.parseInt(value);
        } catch (RuntimeException e) {
            log.warn("登录失败计数读取失败，按放行处理: {}", e.getMessage());
            return null;
        }
    }

    private boolean enabled() {
        return authProperties.getLoginLimit().isEnabled();
    }

    private String key(String account) {
        return KEY_PREFIX + hash(account);
    }

    /** 取 SHA-256 前 8 字节十六进制，避免账号原文进入 Redis 键名。 */
    private String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (Exception e) {
            return Integer.toHexString(value.hashCode());
        }
    }
}
