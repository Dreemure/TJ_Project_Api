package com.tjxt.tjtrade.Model.Query;

import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjcommon.Utils.DateUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.format.annotation.DateTimeFormat;

import java.time.LocalDateTime;

/**
 * 退款申请分页参数。
 * <p>移植自老项目 {@code com.tianji.trade.domain.query.RefundApplyPageQuery}。</p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "退款申请分页参数")
public class RefundApplyPageQuery extends PageQuery {

    @Schema(description = "退款id")
    private Long id;

    @Schema(description = "退款状态，1：待审批，2：取消退款，3：同意退款，4：拒绝退款，5：退款成功，6：退款失败")
    private Integer refundStatus;

    @Schema(description = "订单明细id")
    private Long orderDetailId;

    @Schema(description = "订单id")
    private Long orderId;

    @Schema(description = "学员手机号")
    private String mobile;

    @Schema(description = "申请开始时间")
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    private LocalDateTime applyStartTime;

    @Schema(description = "申请结束时间")
    @DateTimeFormat(pattern = DateUtils.DEFAULT_DATE_TIME_FORMAT)
    private LocalDateTime applyEndTime;
}
