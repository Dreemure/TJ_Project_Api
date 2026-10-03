package com.tjxt.messageservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * <p>
 * 用户通知记录
 * </p>
 */
@Data
@Schema(description = "用户私信表单实体")
public class UserInboxFormDTO {

    @Schema(description = "目标用户id")
    private Long userId;

    @Schema(description = "私信内容")
    private String content;
}

