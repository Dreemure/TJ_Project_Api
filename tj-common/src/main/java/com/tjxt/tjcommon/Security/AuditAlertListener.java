package com.tjxt.tjcommon.Security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * 审计告警监听器：把安全事件聚合成可告警的 WARN。
 * <p>登录失败、forbidden 用内存滑动窗口计数，达到阈值且过了冷却期才打一条 WARN；
 * refresh_reused 每次打一条（重放本身就是强信号）。窗口不落库、不进 Redis，多实例各自计数。</p>
 */
@Component
public class AuditAlertListener implements SecurityAuditListener {

    private static final Logger log = LoggerFactory.getLogger(AuditAlertListener.class);

    private final boolean enabled;
    private final int loginFailureThreshold;
    private final int forbiddenThreshold;
    private final int rateLimitThreshold;
    private final int refreshRejectedThreshold;
    private final long windowMillis;
    private final long cooldownMillis;

    /** 登录失败时间戳（毫秒），只在窗口内保留。 */
    private final Deque<Long> loginFailures = new ArrayDeque<>();
    /** forbidden 时间戳（毫秒）。 */
    private final Deque<Long> forbiddenEvents = new ArrayDeque<>();
    private long lastLoginAlertAt;
    private long lastForbiddenAlertAt;
    private long lastRateLimitAlertAt;
    private long lastRefreshRejectedAlertAt;
    private final Deque<Long> rateLimitedEvents = new ArrayDeque<>();
    private final Deque<Long> refreshRejectedEvents = new ArrayDeque<>();
    private int alerts;

    /**
     * 创建告警监听器。
     *
     * @param enabled               是否启用
     * @param loginFailureThreshold 登录失败阈值
     * @param forbiddenThreshold    forbidden 阈值
     * @param windowSeconds         滑动窗口秒数
     * @param cooldownSeconds       同一规则告警冷却秒数
     */
    public AuditAlertListener(
            @Value("${tj.security.audit.alert.enabled:true}") boolean enabled,
            @Value("${tj.security.audit.alert.login-failure-threshold:10}") int loginFailureThreshold,
            @Value("${tj.security.audit.alert.forbidden-threshold:20}") int forbiddenThreshold,
            @Value("${tj.security.audit.alert.rate-limit-threshold:10}") int rateLimitThreshold,
            @Value("${tj.security.audit.alert.refresh-rejected-threshold:10}") int refreshRejectedThreshold,
            @Value("${tj.security.audit.alert.window-seconds:300}") long windowSeconds,
            @Value("${tj.security.audit.alert.cooldown-seconds:60}") long cooldownSeconds) {
        this.enabled = enabled;
        this.loginFailureThreshold = Math.max(1, loginFailureThreshold);
        this.forbiddenThreshold = Math.max(1, forbiddenThreshold);
        this.rateLimitThreshold = Math.max(1, rateLimitThreshold);
        this.refreshRejectedThreshold = Math.max(1, refreshRejectedThreshold);
        this.windowMillis = Math.max(1, windowSeconds) * 1000L;
        this.cooldownMillis = Math.max(0, cooldownSeconds) * 1000L;
    }

    /**
     * 注册到 {@link SecurityAudit} 的监听器列表。
     */
    @PostConstruct
    public void register() {
        SecurityAudit.addListener(this);
    }

    /**
     * 从监听器列表移除，避免测试或热重启重复注册。
     */
    @PreDestroy
    public void unregister() {
        SecurityAudit.removeListener(this);
    }

    /**
     * 处理一条审计事件。
     *
     * @param event 审计事件
     */
    @Override
    public void onAuditEvent(SecurityAuditEvent event) {
        if (!enabled || event == null || event.event() == null) {
            return;
        }
        switch (event.event()) {
            case "login_failed" -> onLoginFailed();
            case "forbidden" -> onForbidden(event);
            case "rate_limited" -> onRateLimited(event);
            case "refresh_rejected" -> onRefreshRejected();
            case "refresh_reused" -> {
                alerts++;
                log.warn("security alert rule=refresh_reused userId={}",
                        detailOf(event, "userId"));
            }
            default -> {
                // 其余事件不告警，保留给落库/指标监听器
            }
        }
    }

    private synchronized void onLoginFailed() {
        long now = System.currentTimeMillis();
        loginFailures.addLast(now);
        trim(loginFailures, now);
        if (loginFailures.size() >= loginFailureThreshold && cooledDown(lastLoginAlertAt, now)) {
            alerts++;
            lastLoginAlertAt = now;
            log.warn("security alert rule=login_failure_spike count={} window={}s",
                    loginFailures.size(), windowMillis / 1000);
        }
    }

    private synchronized void onForbidden(SecurityAuditEvent event) {
        long now = System.currentTimeMillis();
        forbiddenEvents.addLast(now);
        trim(forbiddenEvents, now);
        if (forbiddenEvents.size() >= forbiddenThreshold && cooledDown(lastForbiddenAlertAt, now)) {
            alerts++;
            lastForbiddenAlertAt = now;
            log.warn("security alert rule=forbidden_spike count={} window={}s method={} path={} roleId={}",
                    forbiddenEvents.size(), windowMillis / 1000,
                    detailOf(event, "method"), detailOf(event, "path"), detailOf(event, "roleId"));
        }
    }

    private synchronized void onRateLimited(SecurityAuditEvent event) {
        long now = System.currentTimeMillis();
        rateLimitedEvents.addLast(now);
        trim(rateLimitedEvents, now);
        if (rateLimitedEvents.size() >= rateLimitThreshold && cooledDown(lastRateLimitAlertAt, now)) {
            alerts++;
            lastRateLimitAlertAt = now;
            log.warn("security alert rule=rate_limited_spike count={} window={}s endpoint={} client={}",
                    rateLimitedEvents.size(), windowMillis / 1000,
                    detailOf(event, "endpoint"), detailOf(event, "client"));
        }
    }

    private synchronized void onRefreshRejected() {
        long now = System.currentTimeMillis();
        refreshRejectedEvents.addLast(now);
        trim(refreshRejectedEvents, now);
        if (refreshRejectedEvents.size() >= refreshRejectedThreshold
                && cooledDown(lastRefreshRejectedAlertAt, now)) {
            alerts++;
            lastRefreshRejectedAlertAt = now;
            log.warn("security alert rule=refresh_rejected_spike count={} window={}s",
                    refreshRejectedEvents.size(), windowMillis / 1000);
        }
    }

    private boolean cooledDown(long lastAt, long now) {
        return now - lastAt >= cooldownMillis;
    }

    private void trim(Deque<Long> timestamps, long now) {
        while (!timestamps.isEmpty() && now - timestamps.peekFirst() > windowMillis) {
            timestamps.pollFirst();
        }
    }

    private String detailOf(SecurityAuditEvent event, String key) {
        if (event.detail() == null || event.detail().isEmpty()) {
            return null;
        }
        try {
            var node = com.alibaba.fastjson2.JSON.parseObject(event.detail());
            return node.getString(key);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 已触发的告警条数，供单测断言。
     *
     * @return 告警次数
     */
    int alerts() {
        return alerts;
    }
}
