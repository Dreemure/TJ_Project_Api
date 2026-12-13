package com.tjxt.tjauth.Model.Dto;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 前端错误日志分页查询条件。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Schema(description = "前端错误日志查询条件")
public class ClientErrorLogQuery extends PageQuery {

    @Schema(description = "来源应用：portal / admin", example = "portal")
    private String app;

    @Schema(description = "错误级别：error / warn / info", example = "error")
    private String level;

    @Schema(description = "开始时间（含）", example = "2026-01-01 00:00:00")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startTime;

    @Schema(description = "结束时间（不含）", example = "2026-01-02 00:00:00")
    @DateTimeFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime endTime;
}
