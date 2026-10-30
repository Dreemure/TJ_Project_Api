package com.tjxt.tjxeam.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * <p>
 * 提交作答表单实体
 * </p>
 *
 * <p><b>为什么 id 校验非空</b>：它必须来自取题接口返回的 {@code examId}。交卷是「给已存在的
 * 作答记录判分」，没有记录就无从判分，所以这里用 {@code @NotNull} 挡在进入业务之前。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "提交作答表单实体")
public class ExamSubmitDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "考试记录id（取题接口返回的 examId）")
    @NotNull(message = "考试记录id不能为空")
    private Long id;

    @Schema(description = "各题作答列表")
    @NotEmpty(message = "作答列表不能为空")
    @Valid
    private List<ExamDetailFormDTO> examDetails;
}
