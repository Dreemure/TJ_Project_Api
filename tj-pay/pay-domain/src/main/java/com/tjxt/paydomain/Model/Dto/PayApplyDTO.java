package com.tjxt.paydomain.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Data;

/**
 * 支付申请参数，供业务服务与支付服务共用。
 * <p>金额须为正、渠道不能为空；当前使用 Builder 构造，没有无参构造器。
 */
@Data
@Builder
@Schema(description = "支付申请参数")
public class PayApplyDTO {

    /** 业务订单号：业务侧的订单主键，支付单与它的幂等关联键 */
    @Schema(description = "业务订单号")
    @NotNull(message = "业务订单id不能为空")
    private Long bizOrderNo;

    /** 下单用户id：第三方支付（如 JSAPI/小程序）需要它换取 openid */
    @Schema(description = "下单用户id")
    @NotNull(message = "下单用户id不能为空")
    private Long bizUserId;

    /** 支付金额，以分为单位：整型避免浮点误差，第三方支付接口也统一按分收 */
    @Schema(description = "支付金额，以分为单位")
    @Min(value = 1, message = "支付金额必须为正数")
    private Integer amount;

    /** 支付渠道编码，例如：aliPay（取值见 PayChannel 枚举名） */
    @Schema(description = "支付渠道编码，例如：aliPay")
    @NotNull(message = "支付渠道编码不能为空")
    private String payChannelCode;

    /** 支付方式：1-h5；2-小程序；3-公众号；4-扫码（取值见 PayType） */
    @Schema(description = "支付方式: 1-h5；2-小程序；3-公众号；4-扫码")
    @NotNull(message = "支付方式不能为空")
    private Integer payType;

    /** 订单中的商品信息：第三方支付要求的商品描述 */
    @Schema(description = "订单中的商品信息")
    @NotNull(message = "订单中的商品信息不能为空")
    private String orderInfo;
}
