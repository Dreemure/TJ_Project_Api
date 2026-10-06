package com.tjxt.payservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 申请支付单的 HTTP 入参表单。
 *
 * <p><b>为什么不用 {@code pay-domain} 的 {@code PayApplyDTO} 直接当 {@code @RequestBody}</b>：
 * 那个类只有 Lombok {@code @Builder}（= 仅有一个全参构造），没有无参构造，
 * 反序列化行为取决于消息转换器的实现细节，属于"能跑但踩线"的写法；
 * 而 {@code pay-domain} 已经完成、不允许再改。因此按本项目 tj-user/tj-message 的约定，
 * 在 pay-service 自己的 {@code Model/Dto} 里声明 HTTP 表单（{@code XxxFormDTO}），
 * 由 Controller 显式转换成 domain DTO 后再进 Service 层。</p>
 *
 * <p>校验注解与 {@code PayApplyDTO} 保持一致：这层是 HTTP 入参的第一道闸，
 * 金额、渠道码、支付方式不能为空/不能为负，脏数据不允许进入支付链路。</p>
 */
@Data
@Schema(description = "支付申请参数（HTTP 表单）")
public class PayApplyFormDTO {

    /** 业务订单号：业务侧订单主键，支付单与它做幂等关联 */
    @Schema(description = "业务订单号")
    @NotNull(message = "业务订单id不能为空")
    private Long bizOrderNo;

    /** 下单用户id */
    @Schema(description = "下单用户id")
    @NotNull(message = "下单用户id不能为空")
    private Long bizUserId;

    /** 支付金额，以分为单位 */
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

    /** 订单中的商品信息，第三方支付要求的商品描述 */
    @Schema(description = "订单中的商品信息")
    @NotNull(message = "订单中的商品信息不能为空")
    private String orderInfo;
}
