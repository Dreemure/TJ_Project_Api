package com.tjxt.tjcourse.Model.Dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 承载提交课程评价回复时所需的表单数据。
 */
@Data
public class CourseEvaluationReplyFormDTO {
    @Positive
    private Long parentId;

    @NotBlank(message = "请输入回复内容")
    @Size(max = 512, message = "回复内容最多 512 个字")
    private String content;
}
