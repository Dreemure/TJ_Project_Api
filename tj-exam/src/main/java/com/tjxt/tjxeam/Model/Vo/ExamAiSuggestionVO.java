package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * AI 为单道主观题生成的建议分与参考评语（仅供教师参考，提交确认后才生效）。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "主观题 AI 辅助批阅建议")
public class ExamAiSuggestionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "作答明细id（exam_record_detail.id）")
    private Long detailId;

    @Schema(description = "题目id")
    private Long questionId;

    @Schema(description = "本题满分")
    private Integer maxScore;

    @Schema(description = "AI 建议得分（已限制在 0 ~ maxScore）")
    private Integer suggestedScore;

    @Schema(description = "AI 参考评语")
    private String suggestedComment;
}
