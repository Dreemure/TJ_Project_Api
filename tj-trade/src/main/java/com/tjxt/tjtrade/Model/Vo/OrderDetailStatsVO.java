package com.tjxt.tjtrade.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 管理端订单明细顶部金额汇总（单位：分）。
 */
@Data
@Schema(description = "管理端订单金额汇总（单位：分）")
public class OrderDetailStatsVO {

    @Schema(description = "累计子订单数")
    private Long totalCount;

    @Schema(description = "累计订单金额（分）")
    private Long totalAmount;

    @Schema(description = "待支付金额（分）")
    private Long unpaidAmount;

    @Schema(description = "已关闭金额（分）")
    private Long closedAmount;

    @Schema(description = "已退款金额（分）")
    private Long refundedAmount;

    @Schema(description = "实收金额（分）")
    private Long paidAmount;
}
