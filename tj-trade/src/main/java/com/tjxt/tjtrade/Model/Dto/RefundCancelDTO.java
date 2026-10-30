package com.tjxt.tjtrade.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 退款取消。
 * <p>移植自老项目 {@code com.tianji.trade.domain.dto.RefundCancelDTO}。</p>
 */
@Schema(description = "退款取消")
@Data
public class RefundCancelDTO {

    @Schema(description = "退款申请id，订单明细id和退款申请id二选一")
    private Long id;

    @Schema(description = "订单明细id，订单明细id和退款申请id二选一")
    private Long orderDetailId;
}
