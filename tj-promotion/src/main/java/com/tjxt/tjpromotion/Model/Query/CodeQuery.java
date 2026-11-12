package com.tjxt.tjpromotion.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 兑换码分页查询条件。
 * <p>分页与排序字段继承自 {@link PageQuery}，其中 {@code toMpPage()} 支持前端传 sortBy/isAsc。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "兑换码查询参数")
public class CodeQuery extends PageQuery {

    @Schema(description = "兑换码对应的优惠券id")
    @NotNull
    private Long couponId;

    @Schema(description = "兑换码状态，1：待兑换，2：已兑换")
    @NotNull
    private Integer status;
}
