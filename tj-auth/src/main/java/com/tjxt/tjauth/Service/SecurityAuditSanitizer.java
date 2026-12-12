package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Entity.SecurityAuditLog;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;

import java.time.LocalDateTime;
import java.util.regex.Pattern;

/**
 * 安全事件落库前的脱敏与字段截断。
 */
public final class SecurityAuditSanitizer {

    static final int MAX_DETAIL_LENGTH = 2000;
    static final int MAX_IP_LENGTH = 45;
    static final int MAX_USER_AGENT_LENGTH = 512;

    private static final Pattern JSON_SECRET = Pattern.compile(
            "(?i)(\"(?:password|passwd|pwd|token|access_token|refresh_token|id_token"
                    + "|authorization|cookie|secret|credential)\"\\s*:\\s*)\"(?:[^\"\\\\]|\\\\.)*\"");
    private static final Pattern KV_SECRET = Pattern.compile(
            "(?i)\\b(password|passwd|pwd|token|access_token|refresh_token|id_token"
                    + "|authorization|cookie|secret|credential)\\b\\s*[=:]\\s*([^\\s,;&}\"\\]]+)");

    private SecurityAuditSanitizer() {
    }

    /**
     * 事件转实体，账号、详情、IP、User-Agent 统一脱敏和截断。
     *
     * @param event 安全事件
     * @return 可落库实体
     */
    public static SecurityAuditLog toEntity(SecurityAuditEvent event) {
        SecurityAuditLog entity = new SecurityAuditLog()
                .setEvent(truncate(event.event(), 64))
                .setAccount(event.account() == null ? null : SecurityAudit.maskAccount(event.account()))
                .setDetail(redact(event.detail()))
                .setIp(truncate(event.ip(), MAX_IP_LENGTH))
                .setUserAgent(truncate(event.userAgent(), MAX_USER_AGENT_LENGTH))
                .setCreatedAt(event.occurredAt() == null ? LocalDateTime.now() : event.occurredAt());
        return entity;
    }

    /**
     * 删除详情中的密码、token 等敏感值并限制长度。
     *
     * @param detail 原始详情
     * @return 脱敏后的详情
     */
    static String redact(String detail) {
        if (detail == null) {
            return null;
        }
        String redacted = JSON_SECRET.matcher(detail).replaceAll("$1\"***\"");
        redacted = KV_SECRET.matcher(redacted).replaceAll("$1=***");
        return truncate(redacted, MAX_DETAIL_LENGTH);
    }

    static String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength - 3) + "...";
    }
}
