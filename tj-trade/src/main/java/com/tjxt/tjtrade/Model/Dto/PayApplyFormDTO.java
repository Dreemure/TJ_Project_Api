package com.tjxt.tjtrade.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 支付申请信息。
 * <p>移植自老项目 {@code com.tianji.trade.domain.dto.PayApplyFormDTO}。</p>
 */
@Schema(description = "支付申请信息")
@Data
public class PayApplyFormDTO {

    @Schema(description = "订单id", requiredMode = Schema.RequiredMode.REQUIRED)
    private Long orderId;

    @Schema(description = "支付渠道码，wxPay,aliPay", requiredMode = Schema.RequiredMode.REQUIRED)
    private String payChannelCode;
}
