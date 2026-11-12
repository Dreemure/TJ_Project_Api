package com.tjxt.tjxeam.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * <p>
 * 单题作答表单实体
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "单题作答表单实体")
public class ExamDetailFormDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "题目id")
    @NotNull(message = "题目id不能为空")
    private Long questionId;

    @Schema(description = "用户答案：单选/判断/主观为单个值，多选为逗号分隔的选项序号（1起始），未作答传空串")
    private String answer;

    @Schema(description = "题目类型，1单选 2多选 3不定向 4判断 5主观；前端会回传，但后端判分一律以题库为准")
    private Integer questionType;
}
