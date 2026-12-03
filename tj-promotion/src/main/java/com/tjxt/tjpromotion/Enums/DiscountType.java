package com.tjxt.tjpromotion.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 优惠券折扣类型。
 * <p>值必须与 {@code db/schema.sql} 的 {@code tj_promotion.coupon.discount_type}（tinyint）一致：
 * 1-每满减，2-折扣，3-无门槛，4-满减。</p>
 * <p>注意：枚举值编号与"常量顺序"无关，老项目的编号就是这套，改编号会让库里存量数据全部错位。</p>
 */
@Getter
public enum DiscountType implements BaseEnum {

    PER_PRICE_DISCOUNT(1, "每满减"),
    RATE_DISCOUNT(2, "折扣"),
    NO_THRESHOLD(3, "无门槛"),
    PRICE_DISCOUNT(4, "满减"),
    ;

    @JSONField(value = true)
    @EnumValue
    final int value;

    final String desc;

    DiscountType(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值转换折扣类型；非法值返回 null。
     *
     * @param value 传入的值
     * @return 优惠类型
     */
    @JSONCreator
    public static DiscountType of(Integer value) {
        if (value == null) {
            return null;
        }
        for (DiscountType type : values()) {
            if (type.equalsValue(value)) {
                return type;
            }
        }
        return null;
    }
}
