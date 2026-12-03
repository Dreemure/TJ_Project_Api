package com.tjxt.tjlearning.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 互动问题分页查询条件。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "互动问题分页查询条件")
public class QuestionPageQuery extends PageQuery {

    // 用户端查询条件
    @Schema(description = "课程id")
    private Long courseId;

    @Schema(description = "小节id", example = "1")
    private Long sectionId;

    @Schema(description = "是否只查询我的问题", example = "1")
    private Boolean onlyMine = false;

}

