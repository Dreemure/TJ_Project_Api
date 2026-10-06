package com.tjxt.tjpromotion.Strategy.Discount;

import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import lombok.RequiredArgsConstructor;

/**
 * 无门槛券：直接抵 {@code value}（分）。
 * <p>与老项目一致：要求订单金额"严格大于"券面额（否则没有抵扣意义）。</p>
 * <p><b>修正</b>：可用性判断保留老口径，但计算时对结果取 {@code min(totalAmount, value)}，
 * 避免"券面额大于订单金额"时把订单算成负数。</p>
 */
@RequiredArgsConstructor
public class NoThresholdDiscount implements Discount {

    private static final String RULE_TEMPLATE = "无门槛抵{}元";

    @Override
    public boolean canUse(int totalAmount, DiscountRuleDTO rule) {
        return totalAmount > rule.value();
    }

    @Override
    public int calculateDiscount(int totalAmount, DiscountRuleDTO rule) {
        return Math.min(totalAmount, rule.value());
    }

    @Override
    public String getRule(DiscountRuleDTO rule) {
        return StringUtils.format(RULE_TEMPLATE, NumberUtils.scaleToStr(rule.value(), 2));
    }
}
