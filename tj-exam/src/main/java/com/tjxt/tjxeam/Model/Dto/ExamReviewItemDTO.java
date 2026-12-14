package com.tjxt.tjxeam.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * 教师批阅单道主观题的打分与评语。
 */
@Data
@Accessors(chain = true)
@Schema(description = "单道主观题批阅表单")
public class ExamReviewItemDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "考试作答明细id（exam_record_detail.id）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "作答明细id不能为空")
    private Long detailId;

    @Schema(description = "老师给分（0 ~ 本题满分）", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotNull(message = "批阅得分不能为空")
    @Min(value = 0, message = "批阅得分不能为负数")
    private Integer score;

    @Schema(description = "批阅评语（可选，最多 500 字）")
    @Size(max = 500, message = "批阅评语最多 500 字")
    private String comment;
}
