package com.tjxt.tjpromotion.Model.Vo;

import com.tjxt.tjpromotion.Enums.CouponStatus;
import com.tjxt.tjpromotion.Enums.DiscountType;
import com.tjxt.tjpromotion.Enums.ObtainType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 优惠券分页数据（管理端"分页查询优惠券"）。
 */
@Data
@Schema(description = "优惠券分页数据")
public class CouponPageVO {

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

    @Schema(description = "获取方式1：手动领取，2：指定发放（通过兑换码兑换）")
    private ObtainType obtainWay;

    @Schema(description = "已使用数量")
    private Integer usedNum;

    @Schema(description = "已发放数量")
    private Integer issueNum;

    @Schema(description = "优惠券总量")
    private Integer totalNum;

    @Schema(description = "优惠券创建时间")
    private LocalDateTime createTime;

    @Schema(description = "发放开始时间")
    private LocalDateTime issueBeginTime;

    @Schema(description = "发放结束时间")
    private LocalDateTime issueEndTime;

    @Schema(description = "有效天数")
    private Integer termDays;

    @Schema(description = "使用有效期开始时间")
    private LocalDateTime termBeginTime;

    @Schema(description = "使用有效期结束时间")
    private LocalDateTime termEndTime;

    @Schema(description = "状态：1-待发放 2-未开始 3-发放中 4-发放结束 5-暂停")
    private CouponStatus status;
}
