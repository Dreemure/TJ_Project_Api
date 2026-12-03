package com.tjxt.tjpromotion.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 优惠券获取方式。
 * <p>值必须与 {@code db/schema.sql} 的 {@code tj_promotion.coupon.obtain_way}（tinyint）一致：
 * 1-手动领取，2-指定发放（通过兑换码兑换）。</p>
 */
@Getter
public enum ObtainType implements BaseEnum {

    PUBLIC(1, "手动领取"),
    ISSUE(2, "发放兑换码"),
    ;

    @JSONField(value = true)
    @EnumValue
    final int value;

    final String desc;

    ObtainType(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值转换获取方式；非法值返回 null。
     *
     * @param value 传入的值
     * @return obtain类型
     */
    @JSONCreator
    public static ObtainType of(Integer value) {
        if (value == null) {
            return null;
        }
        for (ObtainType type : values()) {
            if (type.equalsValue(value)) {
                return type;
            }
        }
        return null;
    }
}
