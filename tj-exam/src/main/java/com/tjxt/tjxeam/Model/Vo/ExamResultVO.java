package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * <p>
 * 交卷结果 VO
 * </p>
 *
 * <p>只返回得分与是否通过：具体每题的批阅结果走「考试记录详情」接口，
 * 交卷响应保持轻量，前端提交后只弹一个提示。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "交卷结果")
public class ExamResultVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "本次得分（含主观题时为客观题已得分，待批阅完成后重算）")
    private Integer score;

    @Schema(description = "试卷总分")
    private Integer totalScore;

    @Schema(description = "是否通过：得分率 >= 60% 且总分大于 0；含主观题待批阅时为 null")
    private Boolean passed;

    @Schema(description = "批阅状态：1已出分，2待批阅，3已批阅")
    private Integer status;

    @Schema(description = "待人工批阅的主观题数量（无主观题或已批阅时为 0）")
    private Integer pendingSubjectiveCount;
}
