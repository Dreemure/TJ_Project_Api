package com.tjxt.tjxeam.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 教师端主观题批阅列表分页查询条件。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "主观题批阅列表分页查询条件")
public class ExamReviewPageQuery extends PageQuery {

    @Schema(description = "课程id（可选）")
    private Long courseId;

    @Schema(description = "小节id（可选）")
    private Long sectionId;

    @Schema(description = "批阅状态筛选：2待批阅，3已批阅；不传则查全部需人工批阅的记录（2和3）")
    private Integer status;
}
