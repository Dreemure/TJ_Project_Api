package com.tjxt.tjcourse.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 提交课程评价的表单。
 *
 * <p><b>为什么没有 userId</b>：评价人从 {@code UserContext} 取（网关透传的 {@code user-info}），
 * 从请求体里收 userId 等于允许替别人评价。</p>
 *
 * @author 虎哥
 */
@Data
@Schema(description = "提交课程评价的表单实体")
public class CourseEvaluationFormDTO {

    @Schema(description = "课程id", example = "1")
    @NotNull(message = "课程id不能为空")
    private Long courseId;

    /**
     * 评分。
     *
     * <p>用 {@code @Min/@Max} 而不是 {@code @Range}：后者是 Hibernate Validator 的扩展注解，
     * 项目统一用 {@code jakarta.validation} 的标准注解（见 {@code UserFormDTO} 等既有 DTO）。</p>
     */
    @Schema(description = "评分：1-5 星", example = "5")
    @NotNull(message = "评分不能为空")
    @Min(value = 1, message = "评分最低 1 星")
    @Max(value = 5, message = "评分最高 5 星")
    private Integer score;

    @Schema(description = "评价内容，可为空（只打分不写评语）", example = "讲得很清楚，案例也实用")
    // 与建表语句的 varchar(512) 对齐；不设 @NotBlank —— 只打分不写字是合理的
    @Size(max = 512, message = "评价内容最多 512 个字")
    private String content;

    @Schema(description = "是否匿名：true 匿名（列表里不显示昵称与头像），默认 false", example = "false")
    private Boolean anonymous;
}
