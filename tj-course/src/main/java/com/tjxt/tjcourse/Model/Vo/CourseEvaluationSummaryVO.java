package com.tjxt.tjcourse.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 课程评价汇总（课程详情页顶部那个"4.8 分 / 126 条评价"）。
 *
 * <p><b>为什么单独一个接口而不是让前端拿列表自己算</b>：列表是分页的，
 * 前端只拿到当前页，算出来的平均分是"这一页的平均分"而不是整门课的 ——
 * 这种错误在数据量小时看不出来，量一大就露馅。平均值必须由数据库对全表算。</p>
 *
 * @author 虎哥
 */
@Data
@Schema(description = "课程评价汇总")
public class CourseEvaluationSummaryVO {

    @Schema(description = "课程id")
    private Long courseId;

    /** 平均分，保留 1 位小数；没有评价时为 0 */
    @Schema(description = "平均分（保留 1 位小数），无评价时为 0", example = "4.8")
    private Double avgScore;

    @Schema(description = "评价总数", example = "126")
    private Long total;

    /**
     * 好评率（4-5 星占比），百分比整数；没有评价时为 0。
     *
     * <p>为什么给这个而不是给 1-5 星的完整分布：前端详情页只展示一个好评率，
     * 完整分布没有落点；需要时再扩展（加个 {@code Map<Integer, Long>} 字段即可，不动已有字段）。</p>
     */
    @Schema(description = "好评率（4-5 星占比），百分比整数，无评价时为 0", example = "92")
    private Integer goodRate;
}
