package com.tjxt.payservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 小程序支付申请参数（HTTP 表单）。
 *
 * <p><b>为什么不复用 {@link PayApplyFormDTO}</b>：它是既有的扫码支付表单，
 * 与本项目其它已完成的接口共用；往它上面加 {@code openId} 会改变既有接口的入参形状
 * （虽然 JSON 反序列化通常兼容，但"加字段"和"保证不影响管理端/用户端"是两回事，
 * 没必要冒这个险）。所以按"只加不改"的原则新开一个表单。</p>
 *
 * <p>字段命名与校验口径与 {@link PayApplyFormDTO} 保持一致，
 * 差异只有一个：多了必填的 {@code openId}。</p>
 */
@Data
@Schema(description = "小程序支付申请参数（HTTP 表单）")
public class MiniAppPayFormDTO {

    @Schema(description = "业务订单号")
    @NotNull(message = "业务订单id不能为空")
    private Long bizOrderNo;

    @Schema(description = "下单用户id")
    @NotNull(message = "下单用户id不能为空")
    private Long bizUserId;

    @Schema(description = "支付金额，以分为单位")
    @Min(value = 1, message = "支付金额必须为正数")
    private Integer amount;

    @Schema(description = "支付渠道编码，小程序支付固定为 wxPay")
    @NotNull(message = "支付渠道编码不能为空")
    private String payChannelCode;

    @Schema(description = "支付方式: 1-h5；2-小程序；3-公众号；4-扫码")
    @NotNull(message = "支付方式不能为空")
    private Integer payType;

    @Schema(description = "订单中的商品信息")
    @NotNull(message = "订单中的商品信息不能为空")
    private String orderInfo;

    /**
     * 用户在本小程序下的 openid。
     *
     * <p>微信 JSAPI 下单**必须**带它（否则统一下单直接失败），
     * 它由微信登录的 {@code code2session} 得到 —— 见 {@code docs/security/authentication.md}。
     */
    @Schema(description = "用户在本小程序下的 openid")
    @NotBlank(message = "openid 不能为空")
    private String openId;
}
