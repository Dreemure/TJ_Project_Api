package com.tjxt.payservice.Model.Dto;

import com.tjxt.payservice.Third.Model.RefundStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 微信回调经「验签 + 解析/解密 + 状态归一」后的业务视图。
 *
 * <p><b>为什么需要这个中间对象</b>：微信 V2 的异步通知是 XML，退款通知的
 * {@code req_info} 还是 AES 加密的，字段名（{@code out_trade_no}/{@code total_fee}/
 * {@code refund_status}）与业务概念（支付单号/金额/退款状态）不是一一对应，
 * 而且 V2 与 V3 的字段名完全不同。把这些**渠道相关的解析细节**收敛在
 * {@link com.tjxt.payservice.Service.IPayNotifyVerifier} 的实现里，
 * 业务层（{@code NotifyServiceImpl}）只消费这个对象，
 * 将来渠道换 V3 时业务层零改动。</p>
 *
 * <p>这是 pay-service 内部对象，<b>不参与任何对外协议</b>（不进 pay-domain、不做 gRPC 传输）。</p>
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WxNotifyData {

    /**
     * 事件/状态字面量，<b>仅用于日志与排障</b>，业务判定一律用下面的具体字段。
     * <p>建议取值：支付通知放 {@code TRANSACTION.SUCCESS}；退款通知放微信原始
     * {@code refund_status}（SUCCESS/CHANGE/REFUNDCLOSE）。</p>
     */
    private String eventType;

    /**
     * 支付单号（微信 {@code out_trade_no}）。
     * <p>支付通知必填；退款通知也可能是 null（本项目只用退款单号定位）。</p>
     */
    private Long payOrderNo;

    /**
     * 退款单号（微信 {@code out_refund_no}）。
     * <p>仅退款通知有值。</p>
     */
    private Long refundOrderNo;

    /**
     * 订单金额，单位：分（微信 {@code total_fee}）。
     * <p>业务层会拿它与支付单金额做等值校验，因此**必须回填**，否则回调会被判为参数非法。</p>
     */
    private Integer amount;

    /**
     * 支付成功时间（微信 {@code time_end}，格式 {@code yyyyMMddHHmmss}）。
     * <p>为空时业务层用当前时间兜底。</p>
     */
    private LocalDateTime successTime;

    /**
     * 归一化后的退款状态（仅退款通知有值）。
     * <p>把微信的 {@code SUCCESS/CHANGE/REFUNDCLOSE/PROCESSING} 翻译成
     * {@link RefundStatus} 的数值语义，业务层不再接触渠道字面量。</p>
     */
    private RefundStatus refundStatus;

    /**
     * 验签通过后的原始（退款通知为解密后）报文，仅用于日志留存。
     * <p>注意不要记录敏感字段（本项目 V2 报文里含金额与商户号，不含密钥）。</p>
     */
    private String raw;
}
