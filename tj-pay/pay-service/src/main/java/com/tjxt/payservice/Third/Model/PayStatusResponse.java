package com.tjxt.payservice.Third.Model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 支付单状态查询结果。
 *
 * @see PayStatus
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PayStatusResponse {

    /** 是否成功（指"查询动作"是否成功，不代表已支付） */
    private boolean success;

    /** 渠道返回的业务状态码 */
    private String code;

    /** 渠道返回的业务消息 */
    private String msg;

    /** 支付单号 */
    private String payOrderNo;

    /**
     * 支付状态，取值见 {@link PayStatus}
     * <p>注意：不同渠道的状态字面量不同（支付宝 TRADE_SUCCESS、微信 SUCCESS），
     * 由各渠道实现负责翻译成本枚举的数值，上层只认这里的数值。</p>
     */
    private Integer payStatus;

    /** 交易单金额（单位：分） */
    private Integer totalAmount;

    /** 支付成功时间 */
    private LocalDateTime successTime;
}
