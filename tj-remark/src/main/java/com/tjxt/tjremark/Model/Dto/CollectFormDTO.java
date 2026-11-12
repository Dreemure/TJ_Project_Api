package com.tjxt.tjremark.Model.Dto;

import com.tjxt.tjmicroservice.Constants.LikeBizType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 收藏表单，collected=true 收藏，false 取消。
 * <p>bizType 为空时默认 COURSE；bizId 与 collected 必填，避免空值拆箱。
 *
 */
@Data
@Schema(description = "收藏记录表单实体")
public class CollectFormDTO {

    @Schema(description = "收藏业务id，bizType=COURSE 时是课程id", example = "1")
    @NotNull(message = "业务id不能为空")
    private Long bizId;

    @Schema(description = "收藏业务类型，为空时默认 COURSE", example = LikeBizType.COURSE)
    private String bizType;

    @Schema(description = "是否收藏，true：收藏；false：取消收藏")
    @NotNull(message = "是否收藏不能为空")
    private Boolean collected;
}
