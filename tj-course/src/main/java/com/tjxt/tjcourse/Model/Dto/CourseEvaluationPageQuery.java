package com.tjxt.tjcourse.Model.Dto;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程评价分页查询条件。
 *
 * <p>继承 tj-common 的 {@link PageQuery} 复用 {@code pageNo / pageSize} 与其上的 {@code @Min} 校验
 * （Controller 加 {@code @Valid} 即可生效）。</p>
 *
 * <p><b>为什么不放开 {@code PageQuery} 自带的 {@code sortBy}</b>：那个字段会直接拼成 SQL 的
 * order by 列名且没有白名单校验。评价列表只有一个合理排序（时间倒序，正好走
 * {@code idx_course_time}），所以排序在 Service 里写死，不暴露给前端。</p>
 *
 * @author 虎哥
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "课程评价分页查询条件")
public class CourseEvaluationPageQuery extends PageQuery {

    @Schema(description = "课程id（必传：评价总是挂在某门课下面）", example = "1")
    @NotNull(message = "课程id不能为空")
    private Long courseId;
}
