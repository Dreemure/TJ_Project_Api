package com.tjxt.tjmedia.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 媒资搜索条件。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "媒资搜索条件")
public class MediaQuery extends PageQuery {

    @Schema(description = "媒资名称关键字")
    private String name;
}

