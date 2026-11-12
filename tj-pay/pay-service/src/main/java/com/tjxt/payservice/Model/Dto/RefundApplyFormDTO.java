package com.tjxt.payservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 申请退款的 HTTP 入参表单。
 *
 * <p><b>为什么不复用 {@code pay-domain} 的 {@code RefundApplyDTO}</b>：理由同
 * {@link PayApplyFormDTO}（domain 侧已定稿不可改，且这里要补 HTTP 入参校验），
 * 由 Controller 显式转换后调用 Service。</p>
 *
 * <p>老项目的退款参数没有校验注解，这里补上"MUST 有值 + 金额为正"：
 * 缺失 {@code bizRefundOrderNo} 会退错单，金额为 0/负数会被渠道驳回但会留下脏流水，
 * 在入口拦住成本最低。<b>这是相对老代码新增的约束</b>，已在报告中声明。</p>
 */
@Data
@Schema(description = "退款请求参数（HTTP 表单）")
public class RefundApplyFormDTO {

    /** 支付时传入的业务订单id：定位要退款的那笔支付单 */
    @Schema(description = "支付时传入的业务订单id")
    @NotNull(message = "业务订单id不能为空")
    private Long bizOrderNo;

    /** 本次要退款的业务订单id（拆单时为子订单id）：退款幂等键 */
    @Schema(description = "本次要退款的业务订单id，因为有拆单，这里是子订单id")
    @NotNull(message = "要退款的业务订单id不能为空")
    private Long bizRefundOrderNo;

    /** 子订单的退款金额，单位为分 */
    @Schema(description = "子订单的退款金额,单位为分")
    @NotNull(message = "退款金额不能为空")
    @Min(value = 1, message = "退款金额必须为正数")
    private Integer refundAmount;
}
