package com.tjxt.tjauth.Model.Entity;

import lombok.Data;

/**
 * 管理端服务端会话。
 *
 * <p>时间使用 epoch 毫秒存储，避免 Redis JSON 与 Java 时间类型之间的格式耦合。</p>
 */
@Data
public class AdminSession {

    private String id;
    private Long userId;
    private Long roleId;
    private String roleName;
    private boolean rememberMe;
    private long createdAt;
    private long lastActiveAt;
    private long expiresAt;
    private String ip;
    private String userAgent;
}
