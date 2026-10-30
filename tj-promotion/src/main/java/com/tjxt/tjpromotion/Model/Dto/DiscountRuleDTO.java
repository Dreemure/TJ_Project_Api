package com.tjxt.tjpromotion.Model.Dto;

import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Enums.DiscountType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.experimental.Accessors;

/**
 * 一条"优惠券折扣规则"的业务载体（与表无关的中间模型）。
 *
 * <p><b>为什么需要它</b>：老项目的折扣计算（{@code DiscountStrategy}）直接吃 {@code Coupon} 实体，
 * 但新契约 {@code PromotionService} 的两个计算 RPC 只给 {@code userCouponIds} + {@code rules}
 * （规则串），拿不到实体。于是把"算折扣真正需要的 4 个字段"抽成这个 DTO：
 * <ul>
 *   <li>来自数据库：{@link #from(Coupon)}；</li>
 *   <li>来自规则串：{@code DiscountRuleCodec.parseRule(String)}。</li>
 * </ul>
 * 两条来源汇成同一种输入，折扣算法与规则描述就都只有一份实现。</p>
 *
 * <p>金额单位统一为<b>分</b>（与 {@code coupon} 表的 discount_value/threshold_amount/max_discount_amount 一致）；
 * {@code discountValue} 在"折扣"类型下是折扣率（8折 = 80）。</p>
 */
@Data
@Accessors(chain = true)
@Schema(description = "优惠券折扣规则")
public class DiscountRuleDTO {

    @Schema(description = "用户券id（user_coupon.id）；仅来自数据库时有值")
    private Long userCouponId;

    @Schema(description = "优惠券模板id（coupon.id）；仅来自数据库时有值")
    private Long couponId;

    @Schema(description = "折扣类型：1-每满减，2-折扣，3-无门槛，4-满减")
    private DiscountType discountType;

    @Schema(description = "使用门槛（分），0 表示无门槛")
    private Integer thresholdAmount;

    @Schema(description = "折扣值（分或折扣率）")
    private Integer discountValue;

    @Schema(description = "最高优惠金额（分），0 表示不限制")
    private Integer maxDiscountAmount;

    @Schema(description = "是否限定作用范围（null 视为不限定）")
    private Boolean specific;

    /**
     * 由优惠券模板实体转换。
     * <p>{@code userCouponId} 取自 {@code coupon.creater}：联表查询 SQL 里写了
     * {@code uc.id AS creater}（老项目约定），没有它就只能拿到模板id，回填不了方案里的用户券id。</p>
     */
    public static DiscountRuleDTO from(Coupon coupon) {
        if (coupon == null) {
            return null;
        }
        return new DiscountRuleDTO()
                .setUserCouponId(coupon.getCreater())
                .setCouponId(coupon.getId())
                .setDiscountType(coupon.getDiscountType())
                .setThresholdAmount(coupon.getThresholdAmount())
                .setDiscountValue(coupon.getDiscountValue())
                .setMaxDiscountAmount(coupon.getMaxDiscountAmount())
                .setSpecific(coupon.getSpecific());
    }

    /** 门槛（分），null 视为 0（无门槛）。 */
    public int threshold() {
        return thresholdAmount == null ? 0 : thresholdAmount;
    }

    /** 折扣值（分/折扣率），null 视为 0。 */
    public int value() {
        return discountValue == null ? 0 : discountValue;
    }

    /** 最高优惠（分），null 视为 0（不限制）。 */
    public int maxDiscount() {
        return maxDiscountAmount == null ? 0 : maxDiscountAmount;
    }
}
