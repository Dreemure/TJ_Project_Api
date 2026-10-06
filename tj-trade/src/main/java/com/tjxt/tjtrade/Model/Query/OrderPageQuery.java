package com.tjxt.tjtrade.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 订单分页查询条件。
 * <p>移植自老项目 {@code com.tianji.trade.domain.query.OrderPageQuery}。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "订单分页查询条件")
public class OrderPageQuery extends PageQuery {

    @Schema(description = "订单状态")
    private Integer status;
}
