package com.tjxt.tjcommon.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * DTO基础属性。
 */
@Data
@Schema(description = "DTO基础属性")
public class BaseDTO {

    @Schema(description = "创建人id")
    private Long creater;

    @Schema(description = "更新人id")
    private Long updater;

    @Schema(description = "创建时间")
    private LocalDateTime createTime;

    @Schema(description = "更新时间")
    private LocalDateTime updateTime;
}
