package com.tjxt.tjpromotion.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 兑换码状态。
 * <p>值必须与 {@code db/schema.sql} 的 {@code tj_promotion.exchange_code.status}（tinyint）一致：
 * 1-待兑换，2-已兑换，3-兑换活动已结束。</p>
 */
@Getter
public enum ExchangeCodeStatus implements BaseEnum {

    UNUSED(1, "待兑换"),
    USED(2, "已兑换"),
    EXPIRED(3, "兑换活动已结束"),
    ;

    @JSONField(value = true)
    @EnumValue
    final int value;

    final String desc;

    ExchangeCodeStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值转换兑换码状态；非法值返回 null。
     *
     * @param value 传入的值
     * @return 兑换编码状态
     */
    @JSONCreator
    public static ExchangeCodeStatus of(Integer value) {
        if (value == null) {
            return null;
        }
        for (ExchangeCodeStatus status : values()) {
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
        ExchangeCodeStatus status = of(value);
        return status == null ? "" : status.desc;
    }
}
