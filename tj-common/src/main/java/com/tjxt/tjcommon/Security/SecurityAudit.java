package com.tjxt.tjcommon.Security;

import com.tjxt.tjcommon.Utils.JsonUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 安全事件审计日志：登录失败、失败锁定、限流命中。
 * <p>统一以 {@code security audit} 前缀输出，方便日志采集与告警；账号只落脱敏值。</p>
 * <p>事件同时分发给已注册的 {@link SecurityAuditListener}（落库、指标），监听失败不影响主流程。</p>
 */
public final class SecurityAudit {

    private static final Logger log = LoggerFactory.getLogger(SecurityAudit.class);

    private static final CopyOnWriteArrayList<SecurityAuditListener> LISTENERS = new CopyOnWriteArrayList<>();

    private SecurityAudit() {
    }

    /**
     * 注册事件监听器。
     *
     * @param listener 监听器
     */
    public static void addListener(SecurityAuditListener listener) {
        if (listener != null) {
            LISTENERS.addIfAbsent(listener);
        }
    }

    /**
     * 移除事件监听器。
     *
     * @param listener 监听器
     */
    public static void removeListener(SecurityAuditListener listener) {
        LISTENERS.remove(listener);
    }

    /**
     * 记录一次登录失败。
     * @param account 登录账号（手机号）
     */
    public static void loginFailed(String account) {
        log.warn("security audit event=login_failed account={}", maskAccount(account));
        publish("login_failed", account, null, null, null);
    }

    /**
     * 记录因失败次数过多被临时锁定。
     * @param account 登录账号
     * @param failures 窗口内失败次数
     */
    public static void loginLocked(String account, int failures) {
        log.warn("security audit event=login_locked account={} failures={}", maskAccount(account), failures);
        publish("login_locked", account, detail("failures", failures), null, null);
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
        publish("rate_limited", null, detail("endpoint", endpoint, "client", client, "limit", limit), null, null);
    }

    /**
     * 记录一次限流命中，并附带请求来源。
     * <p>限流过滤器先于请求上下文绑定执行，需要显式传 IP / UA，否则事件里这两项为空。</p>
     *
     * @param endpoint  端点标识（login / refresh）
     * @param client    客户端标识（IP 或 Cookie 哈希前缀）
     * @param limit     窗口内允许次数
     * @param ip        客户端 IP
     * @param userAgent User-Agent
     */
    public static void rateLimited(String endpoint, String client, int limit, String ip, String userAgent) {
        log.warn("security audit event=rate_limited endpoint={} client={} limit={}/min ip={}",
                endpoint, client, limit, ip);
        publish("rate_limited", null, detail("endpoint", endpoint, "client", client, "limit", limit), ip, userAgent);
    }

    /**
     * 记录一次登录成功。
     * @param account 登录账号（手机号）
     * @param userId 用户 ID
     */
    public static void loginSucceeded(String account, Long userId) {
        log.info("security audit event=login_succeeded account={} userId={}", maskAccount(account), userId);
        publish("login_succeeded", account, detail("userId", userId), null, null);
    }

    /**
     * 记录一次被拒绝的刷新（失效、重放或与当前客户端不匹配）。
     * @param reason 拒绝原因标识
     * @param userId token 里的用户 ID（拿不到时为 null）
     */
    public static void refreshRejected(String reason, Long userId) {
        log.warn("security audit event=refresh_rejected reason={} userId={}", reason, userId);
        publish("refresh_rejected", null, detail("reason", reason, "userId", userId), null, null);
    }

    /**
     * 记录一次 refresh token 重放（旧票据被再次使用，对应会话已撤销）。
     *
     * @param userId token 里的用户 ID（拿不到时为 null）
     */
    public static void refreshReused(Long userId) {
        log.warn("security audit event=refresh_reused userId={}", userId);
        publish("refresh_reused", null, detail("userId", userId), null, null);
    }

    /**
     * 记录一次宽限期内的重复刷新（返回上次签发的令牌，不撤销会话）。
     *
     * @param userId token 里的用户 ID（拿不到时为 null）
     */
    public static void refreshReplayGrace(Long userId) {
        log.info("security audit event=refresh_replay_grace userId={}", userId);
        publish("refresh_replay_grace", null, detail("userId", userId), null, null);
    }

    /**
     * 记录一次网关拒绝的业务请求（权限表或敏感路径规则不通过）。
     */
    public static void forbidden(String method, String path, Long roleId) {
        forbidden(method, path, roleId, null, null);
    }

    /**
     * 记录一次网关拒绝的业务请求，并附带请求来源。
     *
     * @param method    请求方法
     * @param path      请求路径
     * @param roleId    角色 ID
     * @param ip        客户端 IP
     * @param userAgent User-Agent
     */
    public static void forbidden(String method, String path, Long roleId, String ip, String userAgent) {
        log.warn("security audit event=forbidden method={} path={} roleId={}", method, path, roleId);
        publish("forbidden", null, detail("method", method, "path", path, "roleId", roleId), ip, userAgent);
    }

    /**
     * 事件分发，单个监听器异常只记日志，不影响调用方。
     */
    private static void publish(String event, String account, String detail, String ip, String userAgent) {
        if (LISTENERS.isEmpty()) {
            return;
        }
        SecurityAuditEvent auditEvent = new SecurityAuditEvent(
                event,
                account == null ? null : maskAccount(account),
                detail,
                ip,
                userAgent,
                LocalDateTime.now());
        for (SecurityAuditListener listener : LISTENERS) {
            try {
                listener.onAuditEvent(auditEvent);
            } catch (Exception e) {
                log.warn("security audit event dispatch failed event={}", event, e);
            }
        }
    }

    /**
     * 动作详情转 JSON；序列化失败时降级为 null，不能影响主流程。
     */
    private static String detail(Object... keyValues) {
        Map<String, Object> detail = new LinkedHashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            detail.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        }
        try {
            return JsonUtils.toJsonStr(detail);
        } catch (Exception e) {
            log.warn("security audit detail serialize failed", e);
            return null;
        }
    }

    /** 账号只保留前 3 后 4，避免日志出现明文账号。 */
    /**
     * 把外部汇入的审计事件（如网关经 Redis Stream 上报的 forbidden）广播给本地监听器。
     *
     * @param event 外部审计事件
     */
    public static void notify(SecurityAuditEvent event) {
        if (event == null || LISTENERS.isEmpty()) {
            return;
        }
        for (SecurityAuditListener listener : LISTENERS) {
            try {
                listener.onAuditEvent(event);
            } catch (Exception e) {
                log.warn("security audit listener failed: {}", listener.getClass().getName(), e);
            }
        }
    }
    public static String maskAccount(String account) {
        if (account == null || account.length() < 8) {
            return "***";
        }
        return account.substring(0, 3) + "****" + account.substring(account.length() - 4);
    }
}
