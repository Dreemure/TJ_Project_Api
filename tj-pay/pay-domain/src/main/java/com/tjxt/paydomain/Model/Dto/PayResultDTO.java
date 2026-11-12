package com.tjxt.paydomain.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 支付结果。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.sdk.dto.PayResultDTO}，字段与语义 1:1
 * （字段全部 {@code final} + {@code @Builder} + {@code @AllArgsConstructor}，
 * 这是老的不可变形状，保留它可避免业务层误改返回结果）。</p>
 *
 * <p>为什么状态是 int 常量而不是枚举：老项目这些常量（1/2/3）直接与支付流水的
 * {@code status} 列对应，且 {@code msg} 用 {@link #OK} 这个固定串表达"成功"，
 * 属于落库数据与前端判定的协议，切换成枚举会同时破坏数据与调用方。</p>
 */
@Data
@Builder
@Schema(description = "支付结果")
@AllArgsConstructor
public class PayResultDTO {

    /** 支付中：支付单已创建，尚未收到第三方成功回调 */
    public static final int PAYING = 1;
    /** 支付失败：第三方明确返回失败，或支付单已关闭 */
    public static final int FAILED = 2;
    /** 支付成功 */
    public static final int SUCCESS = 3;
    /** 成功时的固定 msg，调用方用它做二次判定 */
    public static final String OK = "ok";

    /** 支付结果，1：支付中，2：支付失败，3：支付成功 */
    @Schema(description = "支付结果，1：支付中，2：支付失败，3：支付成功")
    private final int status;

    /** 支付失败原因：成功时为 {@link #OK} */
    @Schema(description = "支付失败原因")
    private final String msg;

    /** 业务订单号 */
    @Schema(description = "业务订单号")
    private final Long bizOrderId;

    /** 支付流水交易单号（老注释误写为"业务订单号"，为保持 1:1 未改动文档语义） */
    @Schema(description = "业务订单号")
    private final Long payOrderNo;

    /** 支付渠道：取值为 PayChannel 枚举名 */
    @Schema(description = "支付渠道")
    private final String payChannel;

    /** 支付成功时间：未支付成功时为 null */
    @Schema(description = "支付成功时间")
    private final LocalDateTime successTime;
}
