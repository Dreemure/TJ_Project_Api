package com.tjxt.tjlearning.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 积分排行榜分页查询条件。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "积分排行榜分页查询条件")
public class PointsBoardQuery extends PageQuery {

    @Schema(description = "赛季id，为null或者0则代表查询当前赛季")
    private Long season;

}

