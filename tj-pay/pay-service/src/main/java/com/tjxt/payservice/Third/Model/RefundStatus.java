package com.tjxt.payservice.Third.Model;

import com.tjxt.tjcommon.Enums.BaseEnum;
import lombok.Getter;

/**
 * 统一的退款状态。
 *
 * <p>UN_KNOWN 表示"结果未知"（渠道还在处理、或查询时渠道未给出明确结论）——
 * 这种状态**不能当失败处理**，否则会重复退款；本项目按老项目的做法交给定时任务继续对账。</p>
 */
@Getter
public enum RefundStatus implements BaseEnum {

    NOT_COMMIT(0, "退款请求未提交"),
    UN_KNOWN(1, "未知，可能是失败或未完成"),
    SUCCESS(2, "退款成功"),
    FAILED(3, "退款失败"),
    ;

    private final int value;
    private final String desc;

    RefundStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }

    /**
     * 解析值。
     *
     * @param value 传入的值
     * @return 退款状态
     */
    public static RefundStatus ofValue(Integer value) {
        if (value == null) {
            return null;
        }
        for (RefundStatus status : values()) {
            if (status.value == value) {
                return status;
            }
        }
        return null;
    }
}
