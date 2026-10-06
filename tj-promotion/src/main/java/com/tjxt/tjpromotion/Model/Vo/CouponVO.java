package com.tjxt.tjpromotion.Model.Vo;

import com.tjxt.tjpromotion.Enums.DiscountType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户端"可领取的优惠券"信息（发放中的券列表）。
 * <p>{@code available}/{@code received} 是相对<b>当前登录用户</b>算出来的：
 * available=还能领（库存未发完 且 该用户领取数 < 每人限领），received=手里还有未使用的券。</p>
 */
@Data
@Schema(description = "用户端优惠券信息")
public class CouponVO {

    @Schema(description = "优惠券id")
    private Long id;

    @Schema(description = "优惠券名称")
    private String name;

    @Schema(description = "是否限定使用范围")
    private Boolean specific;

    @Schema(description = "优惠券类型，1：每满减，2：折扣，3：无门槛，4：普通满减")
    private DiscountType discountType;

    @Schema(description = "折扣门槛（分），0代表无门槛")
    private Integer thresholdAmount;

    @Schema(description = "折扣值，满减填抵扣金额（分）；打折填折扣值：80 标示打8折")
    private Integer discountValue;

    @Schema(description = "最大优惠金额（分）")
    private Integer maxDiscountAmount;

    @Schema(description = "有效天数")
    private Integer termDays;

    @Schema(description = "使用有效期结束时间")
    private LocalDateTime termEndTime;

    @Schema(description = "是否可以领取")
    private Boolean available;

    @Schema(description = "是否可以使用（手里还有未使用的券）")
    private Boolean received;
}
