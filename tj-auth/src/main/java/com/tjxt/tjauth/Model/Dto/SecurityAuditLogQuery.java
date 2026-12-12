package com.tjxt.tjauth.Model.Dto;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 审计日志分页查询条件。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "审计日志分页查询条件")
public class SecurityAuditLogQuery extends PageQuery {

    @Schema(description = "事件类型")
    private String event;

    @Schema(description = "开始时间（yyyy-MM-dd HH:mm:ss）")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startTime;

    @Schema(description = "结束时间（yyyy-MM-dd HH:mm:ss）")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;
}
