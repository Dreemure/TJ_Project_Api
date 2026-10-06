package com.tjxt.tjpromotion.Strategy.Discount;

import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import lombok.RequiredArgsConstructor;

/**
 * 每满减：每满 {@code threshold} 减 {@code value}，优惠上限 {@code maxDiscount}。
 * <p>与老项目算法一致（循环扣减门槛累加优惠）。</p>
 * <p><b>修正</b>：老项目在 {@code thresholdAmount == 0} 时会死循环（{@code totalAmount -= 0}），
 * 这里对 {@code threshold <= 0} 直接返回 0；{@code maxDiscount <= 0} 视为不限制（schema 语义）。</p>
 */
@RequiredArgsConstructor
public class PerPriceDiscount implements Discount {

    private final static String RULE_TEMPLATE = "每满{}减{}，上限{}";

    @Override
    public boolean canUse(int totalAmount, DiscountRuleDTO rule) {
        int threshold = rule.threshold();
        return threshold > 0 && totalAmount >= threshold;
    }

    @Override
    public int calculateDiscount(int totalAmount, DiscountRuleDTO rule) {
        int threshold = rule.threshold();
        if (threshold <= 0) {
            // 门槛为0的"每满减"没有业务含义，且老实现会死循环，这里直接不给优惠
            return 0;
        }
        int discount = 0;
        int discountValue = rule.value();
        while (totalAmount >= threshold) {
            discount += discountValue;
            totalAmount -= threshold;
        }
        int max = rule.maxDiscount();
        return max <= 0 ? discount : Math.min(discount, max);
    }

    @Override
    public String getRule(DiscountRuleDTO rule) {
        return StringUtils.format(
                RULE_TEMPLATE,
                NumberUtils.scaleToStr(rule.threshold(), 2),
                NumberUtils.scaleToStr(rule.value(), 2),
                NumberUtils.scaleToStr(rule.maxDiscount(), 2));
    }
}
