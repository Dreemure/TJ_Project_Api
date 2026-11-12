package com.tjxt.tjpromotion.Strategy.Discount;

import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import lombok.RequiredArgsConstructor;

/**
 * 满减：满 {@code threshold} 减 {@code value}（金额单位分）。
 * <p><b>修正</b>：老项目 {@code calculateDiscount} 直接返回 discountValue，可能出现"优惠金额 &gt; 订单金额"
 * （例如 10 元券用在 5 元订单上）。这里对结果取 {@code min(totalAmount, value)}，
 * 使 {@code queryDiscountDetailByOrder} 的明细不会把订单算成负数。</p>
 */
@RequiredArgsConstructor
public class PriceDiscount implements Discount {

    private static final String RULE_TEMPLATE = "满{}减{}";

    @Override
    public boolean canUse(int totalAmount, DiscountRuleDTO rule) {
        return totalAmount >= rule.threshold();
    }

    @Override
    public int calculateDiscount(int totalAmount, DiscountRuleDTO rule) {
        return Math.min(totalAmount, rule.value());
    }

    @Override
    public String getRule(DiscountRuleDTO rule) {
        return StringUtils.format(
                RULE_TEMPLATE,
                NumberUtils.scaleToStr(rule.threshold(), 2),
                NumberUtils.scaleToStr(rule.value(), 2)
        );
    }
}
