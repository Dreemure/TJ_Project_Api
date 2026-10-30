package com.tjxt.paydomain.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Builder;
import lombok.Data;

/**
 * 支付申请参数（申请支付单的入参）。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.sdk.dto.PayApplyDTO}，字段与语义 1:1：
 * 这是 pay 对外的核心契约，业务服务（trade 等）与 pay-service 都依赖它，
 * 因此只做技术栈替换——springfox {@code @ApiModel/@ApiModelProperty} → springdoc
 * {@code @Schema}，{@code javax.validation} → {@code jakarta.validation}。</p>
 *
 * <p>为什么保留校验注解：老的 Feign 调用方在 Controller 上用 {@code @Valid} 触发过这些
 * 约束（金额必须为正、渠道码不能为空），迁移后业务层同样靠它们做参数兜底，
 * 去掉等于把脏数据放进支付链路。</p>
 *
 * <p>注意 {@code @Builder} 通过全参构造实现，所以本类**没有无参构造**；
 * 这是老类就有的形状，为保证 1:1 未做调整（如业务层需要反序列化，再单独加
 * {@code @NoArgsConstructor} + {@code @Jacksonized}）。</p>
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
