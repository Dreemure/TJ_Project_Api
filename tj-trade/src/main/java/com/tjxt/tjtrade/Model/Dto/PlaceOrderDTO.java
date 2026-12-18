package com.tjxt.tjtrade.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 下单模型。
 * <p>移植自老项目 {@code com.tianji.trade.domain.dto.PlaceOrderDTO}。</p>
 */
@Data
@Schema(description = "下单模型")
public class PlaceOrderDTO {

    @Schema(description = "要购买的课程id列表，可以只买单个课程")
    @NotNull(message = "你还没有选好课程")
    @Size(min = 1, message = "你还没有选好课程")
    @Size(max = 10, message = "一次最多选购10门课程")
    private List<Long> courseIds;

    @Schema(description = "该订单使用的优惠券id列表，可以为空")
    private List<Long> couponIds;

    @Schema(description = "订单id（预下单接口生成的订单id）")
    @NotNull(message = "订单id不能为空")
    private Long orderId;

    /**
     * 下单请求号（客户端幂等键）：同一个结算页生成的请求号，在拿到下单结果前所有重试都传同一个值。
     * <p>服务端按 (user_id, request_id) 唯一索引去重：同一个请求号再次提交直接返回已落库的订单，
     * 不再重复下单 / 核销优惠券。可选：为空时退化为按 orderId 幂等。</p>
     */
    @Schema(description = "下单请求号（客户端幂等键，重试时保持不变；为空时按 orderId 幂等）")
    @Size(max = 64, message = "下单请求号不能超过64个字符")
    private String requestId;
}
