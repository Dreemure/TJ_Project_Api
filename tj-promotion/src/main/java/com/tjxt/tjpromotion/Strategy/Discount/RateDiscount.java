package com.tjxt.tjpromotion.Strategy.Discount;

import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import lombok.RequiredArgsConstructor;

/**
 * 折扣券：满 {@code threshold} 打 {@code value/10} 折，优惠上限 {@code maxDiscount}（0 表示不限制）。
 * <p>计算方式与老项目一致：扩大100倍向下取整，{@code value} 是折扣率（8折存 80）。</p>
 * <p><b>修正</b>：老项目用 {@code Math.min(maxDiscountAmount, ...)}，当"最高优惠金额"为 0（schema 注明
 * 0 = 不限制）时会把优惠算成 0，等于券失效。这里把 {@code maxDiscount &lt;= 0} 视为不限制。</p>
 */
@RequiredArgsConstructor
public class RateDiscount implements Discount {

    private static final String RULE_TEMPLATE = "满{}打{}折，上限{}元";

    @Override
    public boolean canUse(int totalAmount, DiscountRuleDTO rule) {
        return totalAmount >= rule.threshold();
    }

    @Override
    public int calculateDiscount(int totalAmount, DiscountRuleDTO rule) {
        // 计算折扣，扩大100倍计算，向下取整，单位是分
        int discount = totalAmount * (100 - rule.value()) / 100;
        int max = rule.maxDiscount();
        return max <= 0 ? discount : Math.min(max, discount);
    }

    @Override
    public String getRule(DiscountRuleDTO rule) {
        return StringUtils.format(
                RULE_TEMPLATE,
                NumberUtils.scaleToStr(rule.threshold(), 2),
                NumberUtils.scaleToStr(rule.value(), 1),
                NumberUtils.scaleToStr(rule.maxDiscount(), 2)
        );
    }
}
