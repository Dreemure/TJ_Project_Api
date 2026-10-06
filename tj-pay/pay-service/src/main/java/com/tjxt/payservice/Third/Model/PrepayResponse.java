package com.tjxt.payservice.Third.Model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 预支付下单的响应结果。
 *
 * <p>由第三方支付渠道返回：成功时 {@link #payUrl} 是给前端生成二维码的支付链接；
 * 失败时用 {@link #code} / {@link #msg} / {@link #detail} 描述渠道侧的原始错误，
 * 便于排查（不要吞掉渠道的原始错误码，这是支付类问题定位的唯一线索）。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PrepayResponse {

    /** 是否成功 */
    private boolean success;

    /** 支付链接，用于生成二维码 */
    private String payUrl;

    /** 渠道返回的状态码 */
    private String code;

    /** 渠道返回的消息 */
    private String msg;

    /** 渠道返回的细节说明 */
    private String detail;
}
