package com.tjxt.payservice.Third.Model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 预支付下单的响应结果。
 *
 * <p>由第三方支付渠道返回：
 * <ul>
 *   <li>扫码支付（NATIVE）成功时 {@link #payUrl} 是给前端生成二维码的支付链接；</li>
 *   <li>小程序支付（JSAPI）成功时 {@link #payUrl} 为空，改为返回
 *       {@link #prepayId} / {@link #nonceStr} / {@link #timeStamp} / {@link #signType} /
 *       {@link #paySign}。BFF 将 {@code prepayId} 转成 {@code package} 后交给小程序。</li>
 * </ul>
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

    /** 支付链接，用于生成二维码（仅扫码支付有值） */
    private String payUrl;

    // ==================== 小程序支付（JSAPI）专用 ====================
    // 统一下单返回 prepay_id，后续用商户密钥生成调起支付所需的二次签名。

    /** 预支付交易会话标识，形如 `wx1312000000000000`（有效期 2 小时） */
    private String prepayId;

    /** 随机串 */
    private String nonceStr;

    /** 时间戳（**秒**，不是毫秒 —— 传毫秒微信会报签名错误） */
    private String timeStamp;

    /** 签名方式。V2 固定 `MD5`；V3 是 `RSA`。值错了会直接签名校验失败 */
    private String signType;

    /** 签名 */
    private String paySign;

    /** 渠道返回的状态码 */
    private String code;

    /** 渠道返回的消息 */
    private String msg;

    /** 渠道返回的细节说明 */
    private String detail;
}
