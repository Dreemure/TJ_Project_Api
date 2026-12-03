package com.tjxt.payservice.Third.Model;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 统一的支付状态。
 *
 * <p>各渠道的原始状态字面量不同，在渠道实现里翻译成这里的数值，上层只依赖数值：
 * <ul>
 *   <li>支付宝：WAIT_BUYER_PAY / TRADE_CLOSED / TRADE_SUCCESS / TRADE_FINISHED</li>
 *   <li>微信：NOTPAY / CLOSED / REVOKED / REFUND / SUCCESS</li>
 * </ul>
 * 注意 TRADE_SUCCESS 与 TRADE_FINISHED 都映射为 3（支付成功）：前者是"钱到账"，
 * 后者是"交易结束不可退款"，对本项目的业务判定而言都是"已支付"。</p>
 */
@Getter
public enum PayStatus implements BaseEnum {

    NOT_COMMIT(0, "未提交"),
    WAIT_BUYER_PAY(1, "待支付"),
    TRADE_CLOSED(2, "已关闭"),
    TRADE_SUCCESS(3, "支付成功"),
    TRADE_FINISHED(3, "支付成功"),
    ;

    private final int value;
    private final String desc;

    PayStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 按数值找枚举（找不到返回 null）。
     * <p>注意与 {@link #valueOf(String)} 区分：后者按名字匹配渠道返回的字面量。</p>
     * @param value 传入的值
     * @return 支付状态
     */
    public static PayStatus ofValue(Integer value) {
        if (value == null) {
            return null;
        }
        for (PayStatus status : values()) {
            if (status.value == value) {
                return status;
            }
        }
        return null;
    }
}
