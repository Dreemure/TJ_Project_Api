package com.tjxt.tjpromotion.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 我的优惠券分页查询条件。
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "用户优惠券查询参数")
public class UserCouponQuery extends PageQuery {

    @Schema(description = "优惠券状态，1：未使用，2：已使用，3：已过期")
    @NotNull
    private Integer status;
}
