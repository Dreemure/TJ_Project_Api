package com.tjxt.tjpromotion.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

/**
 * 优惠券分页查询条件（管理端）。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Accessors(chain = true)
@Schema(description = "优惠券查询参数")
public class CouponQuery extends PageQuery {

    @Schema(description = "优惠券折扣类型：1：每满减，2：折扣，3：无门槛，4：满减")
    private Integer type;

    @Schema(description = "优惠券状态，1：待发放，2：未开始，3：发放中，4：发放结束，5：暂停")
    private Integer status;

    @Schema(description = "优惠券名称（模糊匹配）")
    private String name;
}
