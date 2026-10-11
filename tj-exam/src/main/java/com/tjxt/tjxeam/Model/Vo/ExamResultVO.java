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

    @Schema(description = "本次得分（主观题不自动给分，见实现类注释）")
    private Integer score;

    @Schema(description = "是否通过：得分率 >= 60% 且总分大于 0")
    private Boolean passed;
}
