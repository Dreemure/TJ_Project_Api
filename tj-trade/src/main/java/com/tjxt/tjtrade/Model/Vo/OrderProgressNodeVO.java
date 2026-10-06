package com.tjxt.tjtrade.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 订单进度节点。
 * <p>移植自老项目 {@code com.tianji.trade.domain.vo.OrderProgressNodeVO}。</p>
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "订单进度节点")
public class OrderProgressNodeVO {

    @Schema(description = "订单进度节点名称")
    private String name;

    @Schema(description = "订单进度节点名称对应的时间")
    private LocalDateTime time;
}
