package com.tjxt.tjpromotion.Enums;

import com.alibaba.fastjson2.annotation.JSONCreator;
import com.alibaba.fastjson2.annotation.JSONField;
import com.baomidou.mybatisplus.annotation.EnumValue;
import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 优惠券配置状态。
 * <p>值必须与 {@code db/schema.sql} 的 {@code tj_promotion.coupon.status}（tinyint）一致：
 * 1-待发放，2-未开始，3-发放中，4-发放结束，5-暂停。</p>
 * <p>与 tj-user 的写法保持一致：{@code @JSONField(value=true)} 负责 fastjson2 序列化为数值，
 * {@code @EnumValue} 负责 MyBatis-Plus 按数值读写；字段包级可见，省掉一次 setAccessible。</p>
 */
@Getter
public enum CouponStatus implements BaseEnum {

    DRAFT(1, "待发放"),
    UN_ISSUE(2, "未开始"),
    ISSUING(3, "发放中"),
    FINISHED(4, "发放结束"),
    PAUSE(5, "暂停"),
    ;

    @JSONField(value = true)
    @EnumValue
    final int value;

    final String desc;

    CouponStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值转换优惠券状态；非法值返回 null（与老项目一致，调用方自行判空）。
     *
     * @param value 传入的值
     * @return 优惠券状态
     */
    @JSONCreator
    public static CouponStatus of(Integer value) {
        if (value == null) {
            return null;
        }
        for (CouponStatus status : values()) {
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
        CouponStatus status = of(value);
        return status == null ? "" : status.desc;
    }
}
