package com.tjxt.tjauth.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 安全审计日志实体，对应 security_audit_log 表。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("security_audit_log")
public class SecurityAuditLog implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 主键 */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /** 事件类型 */
    private String event;

    /** 账号（脱敏） */
    private String account;

    /** 事件详情（JSON，已脱敏） */
    private String detail;

    /** 客户端 IP */
    private String ip;

    /** User-Agent */
    private String userAgent;

    /** 事件时间 */
    private LocalDateTime createdAt;
}
