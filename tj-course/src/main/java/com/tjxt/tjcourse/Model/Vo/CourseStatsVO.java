package com.tjxt.tjcourse.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 管理端课程列表顶部状态统计。
 */
@Data
@Schema(description = "管理端课程状态统计")
public class CourseStatsVO {

    @Schema(description = "课程总数量（四类状态之和）")
    private Long total;

    @Schema(description = "待上架课程数（status=1）")
    private Long pendingCount;

    @Schema(description = "已上架课程数（status=2）")
    private Long onShelfCount;

    @Schema(description = "已下架课程数（status=3）")
    private Long offShelfCount;

    @Schema(description = "已完结课程数（status=4）")
    private Long finishedCount;
}
