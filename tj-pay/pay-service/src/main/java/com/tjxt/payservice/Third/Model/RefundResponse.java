package com.tjxt.payservice.Third.Model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 退款申请/退款查询的统一结果。
 *
 * @see RefundStatus
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RefundResponse {

    /** 是否成功（指"请求动作"是否成功，退款是否到账看 {@link #status}） */
    private Boolean success;

    /** 退款渠道，例如 ALIPAY_ACCOUNT / ORIGINAL（微信为渠道原值） */
    private String channel;

    /** 退款金额（单位：分） */
    private Integer amount;

    /**
     * 退款状态，取值见 {@link RefundStatus}
     */
    private Integer status;

    /** 渠道返回的状态码 */
    private String code;

    /** 渠道返回的消息 */
    private String msg;

    /**
     * 是否退款成功
     *
     * @return 本次条件判断的结果
     */
    public boolean refundSuccess() {
        return RefundStatus.SUCCESS.equalsValue(status);
    }

    /**
     * 是否退款处理中（结果未知，需要后续再查）
     *
     * @return 本次条件判断的结果
     */
    public boolean refunding() {
        return RefundStatus.UN_KNOWN.equalsValue(status);
    }

    /**
     * 是否退款失败
     *
     * @return 本次条件判断的结果
     */
    public boolean refundFailed() {
        return RefundStatus.FAILED.equalsValue(status);
    }
}
