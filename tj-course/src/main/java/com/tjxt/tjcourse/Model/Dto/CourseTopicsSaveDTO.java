package com.tjxt.tjcourse.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * 一次保存课程目录和题目绑定。
 */
@Schema(description = "一次保存课程目录和题目绑定")
public record CourseTopicsSaveDTO(
        @NotEmpty List<@NotNull @Valid CataSaveDTO> chapters,
        @NotNull List<@NotNull @Valid CataSubjectDTO> subjects
) {
}
