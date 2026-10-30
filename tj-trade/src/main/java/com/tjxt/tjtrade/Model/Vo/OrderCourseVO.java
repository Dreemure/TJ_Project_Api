package com.tjxt.tjtrade.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 订单中课程信息。
 * <p>移植自老项目 {@code com.tianji.trade.domain.vo.OrderCourseVO}。</p>
 */
@Data
@Schema(description = "订单中课程信息")
public class OrderCourseVO {

    @Schema(description = "课程id")
    private Long id;

    @Schema(description = "课程名称")
    private String name;

    @Schema(description = "课程封面url")
    private String coverUrl;

    @Schema(description = "课程价格，单位分")
    private Integer price;
}
