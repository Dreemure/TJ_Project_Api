package com.tjxt.paydomain.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;

/**
 * 退款结果。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.sdk.dto.RefundResultDTO}，字段与语义 1:1。
 * 注意 {@code @Schema(description = "支付结果")} 是老类原本的描述（复制粘贴遗留），
 * 为保持 1:1 与原样对照，未改写。</p>
 *
 * <p>为什么保留 {@code success()/running()/failed()} 三个静态工厂：
 * pay-service 侧所有构造退款结果的代码都走它们，语义（成功时 msg 固定为 {@link #OK}，
 * 进行中不带 msg）是靠这三个方法统一的；如果调用方直接 {@code builder()}，
 * 很容易出现"成功但 msg 为空"的不一致数据，因此整体搬过来。</p>
 */
@Data
@Schema(description = "支付结果")
@AllArgsConstructor
@Builder
public class RefundResultDTO {

    /** 退款中：已受理，等待第三方异步结果 */
    public static final int RUNNING = 1;
    /** 退款失败 */
    public static final int FAILED = 2;
    /** 退款成功 */
    public static final int SUCCESS = 3;
    /** 成功时的固定 msg */
    public static final String OK = "ok";

    /** 退款状态，1：退款中，2：退款失败，3：退款成功 */
    @Schema(description = "退款状态，1：退款中，2：退款失败，3：退款成功")
    private int status;

    /** 支付失败原因 */
    @Schema(description = "支付失败原因")
    private String msg;

    /** 业务端支付订单号 */
    @Schema(description = "业务端支付订单号")
    private Long bizPayOrderId;

    /** 业务端退款订单号 */
    @Schema(description = "业务端退款订单号")
    private Long bizRefundOrderId;

    /** 支付流水交易单号 */
    @Schema(description = "支付流水交易单号")
    private Long payOrderNo;

    /** 退款交易单号 */
    @Schema(description = "退款交易单号")
    private Long refundOrderNo;

    /** 支付渠道 */
    @Schema(description = "支付渠道")
    private String payChannel;

    /** 退款渠道：取值见 RefundChannelEnum */
    @Schema(description = "退款渠道")
    private String refundChannel;

    /**
     * 构造"退款成功"的结果，msg 固定为 {@link #OK}。
     *
     * @return builder，调用方只需再补单号等字段
     */
    public static RefundResultDTOBuilder success() {
        return builder().status(SUCCESS).msg(OK);
    }

    /**
     * 构造"退款中"的结果。进行中不带 msg，避免把中间态当成失败原因展示。
     *
     * @return builder
     */
    public static RefundResultDTOBuilder running() {
        return builder().status(RUNNING);
    }

    /**
     * 构造"退款失败"的结果，失败原因由调用方补充。
     *
     * @return builder
     */
    public static RefundResultDTOBuilder failed() {
        return builder().status(FAILED);
    }
}
