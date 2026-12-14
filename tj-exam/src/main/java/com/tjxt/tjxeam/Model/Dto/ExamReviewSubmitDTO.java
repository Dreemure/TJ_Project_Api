package com.tjxt.tjxeam.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * 教师提交整张试卷主观题批阅结果的请求表单。
 * <p>必须一次性提交该试卷全部主观题的得分，不允许只批一半。</p>
 */
@Data
@Accessors(chain = true)
@Schema(description = "提交主观题批阅结果表单")
public class ExamReviewSubmitDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "本次考试所有主观题的批阅明细", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotEmpty(message = "请提供所有主观题的批阅结果")
    @Valid
    private List<ExamReviewItemDTO> items;
}
