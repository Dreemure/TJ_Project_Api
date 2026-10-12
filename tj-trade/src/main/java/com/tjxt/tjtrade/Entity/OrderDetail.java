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
 * 订单明细
 * </p>
 *
 * <p>表结构依据 {@code db/schema.sql} 的 {@code tj_trade.order_detail}。
 * 该表没有 deleted 列。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("order_detail")
public class OrderDetail implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 订单明细id */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 订单id */
    @TableField
    private Long orderId;

    /** 用户id */
    @TableField
    private Long userId;

    /** 课程id */
    @TableField
    private Long courseId;

    /** 课程价格，单位分 */
    @TableField
    private Integer price;

    /** 课程名称 */
    @TableField
    private String name;

    /** 封面地址 */
    @TableField
    private String coverUrl;

    /** 课程学习有效期，单位：月。从付款时间开始算；空表示永久有效 */
    @TableField
    private Integer validDuration;

    /** 课程学习过期时间，支付成功开始计时 */
    @TableField
    private LocalDateTime courseExpireTime;

    /** 折扣金额，单位分 */
    @TableField
    private Integer discountAmount;

    /** 实付金额，单位分 */
    @TableField
    private Integer realPayAmount;

    /** 订单详情状态，1：待支付，2：已支付，3：已关闭，4：已完成，5：已报名 */
    @TableField
    private Integer status;

    /** 退款状态，1：待审批，2：取消退款，3：同意退款，4：拒绝退款，5：退款成功，6：退款失败 */
    @TableField
    private Integer refundStatus;

    /** 支付渠道名称 */
    @TableField
    private String payChannel;

    /** 创建时间（自动填充） */
    @TableField
    private LocalDateTime createTime;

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
