package com.tjxt.tjtrade.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * 支付渠道信息。
 * <p>移植自老项目 {@code com.tianji.trade.domain.vo.PayChannelVO}。</p>
 */
@Data
@Schema(description = "支付渠道信息")
public class PayChannelVO {

    @Schema(description = "支付渠道id")
    private Long id;

    @Schema(description = "支付渠道名称")
    private String name;

    @Schema(description = "支付渠道编码，唯一标示")
    private String channelCode;

    @Schema(description = "渠道优先级，数字越小优先级越高")
    private Integer channelPriority;

    @Schema(description = "渠道图标")
    private String channelIcon;
}
