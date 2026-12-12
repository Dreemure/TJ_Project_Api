package com.tjxt.tjcommon.Security;

import java.time.LocalDateTime;

/**
 * 安全审计事件，供落库、指标和告警消费。
 *
 * @param event      事件类型
 * @param account    账号（已脱敏）
 * @param detail     详情（JSON，不含密码、token 原文）
 * @param ip         客户端 IP，可为空
 * @param userAgent  User-Agent，可为空
 * @param occurredAt 发生时间
 */
public record SecurityAuditEvent(
        String event,
        String account,
        String detail,
        String ip,
        String userAgent,
        LocalDateTime occurredAt) {

    /**
     * 补齐请求来源信息，已有值不覆盖。
     *
     * @param requestIp    请求 IP
     * @param requestAgent 请求 User-Agent
     * @return 补齐后的事件
     */
    public SecurityAuditEvent withRequest(String requestIp, String requestAgent) {
        return new SecurityAuditEvent(
                event,
                account,
                detail,
                ip == null || ip.isBlank() ? requestIp : ip,
                userAgent == null || userAgent.isBlank() ? requestAgent : userAgent,
                occurredAt);
    }
}
