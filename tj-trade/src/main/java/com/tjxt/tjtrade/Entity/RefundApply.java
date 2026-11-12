package com.tjxt.tjtrade.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 退款申请
 * </p>
 *
 * <p>表结构依据 {@code db/schema.sql} 的 {@code tj_trade.refund_apply}。
 * 与老项目 PO 的一处差异：schema 里还有一列 {@code pay_order_no}（流水支付单号），
 * 老 PO 漏了，这里按 schema 补上（老代码查询详情时是从 order 表取流水号的，补上不影响既有逻辑）。</p>
 *
 * <p>另一处<b>有意保留</b>的差异：schema 里 {@code refund_amount} 是 {@code bigint}，
 * 老 PO 用的是 {@code Integer}。这里沿用 {@code Integer} —— 它由
 * {@code order_detail.real_pay_amount}（int）赋值、要传给支付侧的退款金额 DTO（Integer），
 * 改成 Long 会连锁改动多处且无收益。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("refund_apply")
public class RefundApply implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 退款id */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 订单明细id */
    @TableField
    private Long orderDetailId;

    /** 订单id */
    @TableField
    private Long orderId;

    /** 流水支付单号（schema 有、老 PO 无） */
    @TableField
    private Long payOrderNo;

    /** 退款单号，每次退款的唯一标示 */
    @TableField
    private Long refundOrderNo;

    /** 订单所属用户id */
    @TableField
    private Long userId;

    /** 退款金额，单位分 */
    @TableField
    private Integer refundAmount;

    /** 退款状态，1：待审批，2：取消退款，3：同意退款，4：拒绝退款，5：退款成功，6：退款失败 */
    @TableField
    private Integer status;

    /** 退款状态描述 */
    @TableField
    private String message;

    /** 申请退款原因 */
    @TableField
    private String refundReason;

    /** 退款原因描述 */
    @TableField
    private String questionDesc;

    /** 审批人id */
    @TableField
    private Long approver;

    /** 审批意见 */
    @TableField
    private String approveOpinion;

    /** 审批备注 */
    @TableField
    private String remark;

    /** 退款渠道 */
    @TableField
    private String refundChannel;

    /** 退款失败原因 */
    @TableField
    private String failedReason;

    /** 创建退款申请时间（自动填充） */
    @TableField
    private LocalDateTime createTime;

    /** 审批时间 */
    @TableField
    private LocalDateTime approveTime;

    /** 退款完成时间（成功或失败） */
    @TableField
    private LocalDateTime finishTime;

    /** 更新时间（自动填充） */
    @TableField
    private LocalDateTime updateTime;

    /**
     * 创建人（自动填充）
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：MP 3.5.x 只在字段上有
     * {@code @TableField(fill = ...)} 时才会调用 {@code MyBatisAutoFillHandler}；
     * 而本表的 {@code creater} 是 {@code bigint NOT NULL} 且无默认值，
     * 漏了注解插入会直接报 {@code 1364 Field 'creater' doesn't have a default value}。</p>
     *
     * <p>注意：{@code RefundApplyServiceImpl#applyRefund} 里显式
     * {@code setCreater(userId)} 只解决了 {@code creater} 一列，
     * 没有本注解时 {@code updater}/{@code createTime} 依旧没人填，照样 1364。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人（自动填充）
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有注解填充器不会执行
     * （原因同上），而 {@code updater} 同样是 {@code bigint NOT NULL} 无默认值。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;
}
