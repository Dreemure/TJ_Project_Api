package com.tjxt.tjauth.Model.Vo;

import com.tjxt.tjauth.Entity.SecurityAuditLog;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 审计日志查询结果。
 */
@Data
@Schema(description = "审计日志")
public class SecurityAuditLogVO {

    @Schema(description = "主键")
    private Long id;

    @Schema(description = "事件类型")
    private String event;

    @Schema(description = "账号（脱敏）")
    private String account;

    @Schema(description = "事件详情（JSON，已脱敏）")
    private String detail;

    @Schema(description = "客户端 IP")
    private String ip;

    @Schema(description = "User-Agent")
    private String userAgent;

    @Schema(description = "事件时间")
    private LocalDateTime createdAt;

    public SecurityAuditLogVO(SecurityAuditLog log) {
        this.id = log.getId();
        this.event = log.getEvent();
        this.account = log.getAccount();
        this.detail = log.getDetail();
        this.ip = log.getIp();
        this.userAgent = log.getUserAgent();
        this.createdAt = log.getCreatedAt();
    }
}
