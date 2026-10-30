package com.tjxt.tjpromotion.Strategy.Discount;

import com.tjxt.tjpromotion.Enums.DiscountType;

import java.util.EnumMap;

/**
 * 折扣策略工厂：一个 {@link DiscountType} 对应一个 {@link Discount} 实现。
 * <p>用 {@link EnumMap} 静态注册（老项目写法）：无 Spring 依赖、无反射，取用是 O(1)。</p>
 */
public class DiscountStrategy {

    private final static EnumMap<DiscountType, Discount> STRATEGIES;

    static {
        STRATEGIES = new EnumMap<>(DiscountType.class);
        STRATEGIES.put(DiscountType.NO_THRESHOLD, new NoThresholdDiscount());
        STRATEGIES.put(DiscountType.PER_PRICE_DISCOUNT, new PerPriceDiscount());
        STRATEGIES.put(DiscountType.RATE_DISCOUNT, new RateDiscount());
        STRATEGIES.put(DiscountType.PRICE_DISCOUNT, new PriceDiscount());
    }

    private DiscountStrategy() {
    }

    /**
     * 按折扣类型取策略。
     *
     * @param type 折扣类型，1：每满减，2：折扣，3：无门槛，4：满减
     * @return 对应策略；类型为空或不在枚举内时返回 null，调用方需判空（与老项目一致）
     */
    public static Discount getDiscount(DiscountType type) {
        return type == null ? null : STRATEGIES.get(type);
    }
}
