package com.tjxt.paydomain.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 退款请求参数。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.sdk.dto.RefundApplyDTO}，字段与语义 1:1。</p>
 *
 * <p>为什么同时保留 {@code @NoArgsConstructor} 与 {@code @Builder}：
 * 老类两者都有——builder 供代码里构造请求，无参构造供 JSON 反序列化
 * （Feign/HTTP 入参、以及现在的 gRPC 调用方都可能需要），删掉任意一个都会破坏一种用法。</p>
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@Schema(description = "退款请求参数")
public class RefundApplyDTO {

    /** 支付时传入的业务订单id：定位要退款的那笔支付单 */
    @Schema(description = "支付时传入的业务订单id")
    private Long bizOrderNo;

    /** 本次要退款的业务订单id，因为有拆单，这里是子订单id：退款幂等键 */
    @Schema(description = "本次要退款的业务订单id，因为有拆单，这里是子订单id")
    private Long bizRefundOrderNo;

    /** 子订单的退款金额,单位为分：与支付金额同单位，避免小数误差 */
    @Schema(description = "子订单的退款金额,单位为分")
    private Integer refundAmount;
}
