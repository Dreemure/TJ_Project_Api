package com.tjxt.tjpromotion.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 用户券状态。
 * <p>值必须与 {@code db/schema.sql} 的 {@code tj_promotion.user_coupon.status}（tinyint）一致：
 * 1-未使用，2-已使用，3-已失效（过期）。</p>
 */
@Getter
public enum UserCouponStatus implements BaseEnum {

    UNUSED(1, "未使用"),
    USED(2, "已使用"),
    EXPIRED(3, "已过期"),
    ;

    @JSONField(value = true)
    @EnumValue
    final int value;

    final String desc;

    UserCouponStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值转换用户券状态；非法值返回 null。
     *
     * @param value 传入的值
     * @return 用户优惠券状态
     */
    @JSONCreator
    public static UserCouponStatus of(Integer value) {
        if (value == null) {
            return null;
        }
        for (UserCouponStatus status : values()) {
            if (status.equalsValue(value)) {
                return status;
            }
        }
        return null;
    }

    /**
     * 按数值取描述，取不到返回空串。
     *
     * @param value 传入的值
     * @return 生成或查询得到的降序文本
     */
    public static String desc(Integer value) {
        UserCouponStatus status = of(value);
        return status == null ? "" : status.desc;
    }
}
