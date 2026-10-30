package com.tjxt.paydomain.Constants;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 支付方式枚举。
 *
 * <p>实现 {@link BaseEnum}：项目里统一用 {@code BaseEnum} 做"值 ↔ 描述"的转换
 * （例如接口返回 VO 时把 int 转成中文），所以迁移时保留这个实现，字段名
 * {@code value}/{@code desc} 与 Lombok {@code @Getter} 生成的
 * {@code getValue()}/{@code getDesc()} 就是 {@code BaseEnum} 契约本身。</p>
 *
 * <p>数值 1~4 会随 {@code PayApplyDTO.payType} 一起落库/传输，**不可调整**。</p>
 */
@Getter
public enum PayType implements BaseEnum {
    JSAPI(1, "网页支付JS"),
    MINI_APP(2, "小程序支付"),
    APP(3, "APP支付"),
    NATIVE(4, "扫码支付"),
    ;

    /**
     * 落库/传输用的数值。
     */
    private final int value;
    /**
     * 中文描述，仅用于展示。
     */
    private final String desc;

    PayType(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }
}
