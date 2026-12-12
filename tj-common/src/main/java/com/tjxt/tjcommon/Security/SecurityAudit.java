package com.tjxt.tjcommon.Security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 安全事件审计日志：登录失败、失败锁定、限流命中。
 * <p>统一以 {@code security audit} 前缀输出，方便日志采集与告警；账号只落脱敏值。</p>
 */
public final class SecurityAudit {

    private static final Logger log = LoggerFactory.getLogger(SecurityAudit.class);

    private SecurityAudit() {
    }

    /**
     * 记录一次登录失败。
     * @param account 登录账号（手机号）
     */
    public static void loginFailed(String account) {
        log.warn("security audit event=login_failed account={}", mask(account));
    }

    /**
     * 记录因失败次数过多被临时锁定。
     * @param account 登录账号
     * @param failures 窗口内失败次数
     */
    public static void loginLocked(String account, int failures) {
        log.warn("security audit event=login_locked account={} failures={}", mask(account), failures);
    }

    /**
     * 记录一次限流命中。
     * @param endpoint 端点标识（login / refresh）
     * @param client 客户端标识（IP 或 Cookie 哈希前缀）
     * @param limit 窗口内允许次数
     */
    public static void rateLimited(String endpoint, String client, int limit) {
        log.warn("security audit event=rate_limited endpoint={} client={} limit={}/min",
                endpoint, client, limit);
    }

    /**
     * 记录一次登录成功。
     * @param account 登录账号（手机号）
     * @param userId 用户 ID
     */
    public static void loginSucceeded(String account, Long userId) {
        log.info("security audit event=login_succeeded account={} userId={}", mask(account), userId);
    }

    /**
     * 记录一次被拒绝的刷新（失效、重放或与当前客户端不匹配）。
     * @param reason 拒绝原因标识
     * @param userId token 里的用户 ID（拿不到时为 null）
     */
    public static void refreshRejected(String reason, Long userId) {
        log.warn("security audit event=refresh_rejected reason={} userId={}", reason, userId);
    }

    /**
     * 记录一次 refresh token 重放（旧票据被再次使用，对应会话已撤销）。
     *
     * @param userId token 里的用户 ID（拿不到时为 null）
     */
    public static void refreshReused(Long userId) {
        log.warn("security audit event=refresh_reused userId={}", userId);
    }

    /**
     * 记录一次宽限期内的重复刷新（返回上次签发的令牌，不撤销会话）。
     *
     * @param userId token 里的用户 ID（拿不到时为 null）
     */
    public static void refreshReplayGrace(Long userId) {
        log.info("security audit event=refresh_replay_grace userId={}", userId);
    }

    /**
     * 记录一次网关拒绝的业务请求（权限表或敏感路径规则不通过）。
     */
    public static void forbidden(String method, String path, Long roleId) {
        log.warn("security audit event=forbidden method={} path={} roleId={}", method, path, roleId);
    }

    /** 手机号只保留前 3 后 4，避免日志出现明文账号。 */
    private static String mask(String account) {
        if (account == null || account.length() < 8) {
            return "***";
        }
        return account.substring(0, 3) + "****" + account.substring(account.length() - 4);
    }
}
