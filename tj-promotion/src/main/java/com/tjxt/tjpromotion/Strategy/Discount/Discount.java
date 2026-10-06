package com.tjxt.tjpromotion.Strategy.Discount;

import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;

/**
 * <p>优惠券折扣功能接口</p>
 * <p>与老项目 {@code com.tianji.promotion.strategy.discount.Discount} 的唯一差别：入参由
 * {@code Coupon} 实体换成 {@link DiscountRuleDTO}（只承载"算折扣需要的 4 个字段"）。
 * 这样做是因为新契约的优惠计算 RPC 只给规则串、拿不到实体，而算法本身必须与数据库来源共用一份。</p>
 */
public interface Discount {

    /**
     * 判断当前价格是否满足优惠券使用限制。
     *
     * @param totalAmount 订单总价（分）
     * @param rule        折扣规则
     * @return 是否可以使用优惠券
     */
    boolean canUse(int totalAmount, DiscountRuleDTO rule);

    /**
     * 计算折扣金额。
     *
     * @param totalAmount 总金额（分）
     * @param rule        折扣规则
     * @return 折扣金额（分）
     */
    int calculateDiscount(int totalAmount, DiscountRuleDTO rule);

    /**
     * 根据优惠券规则返回规则描述信息（用于订单详情的"优惠明细"展示）。
     *
     * @param rule 折扣规则
     * @return 规则描述，如 {@code 满100减10}
     */
    String getRule(DiscountRuleDTO rule);
}
