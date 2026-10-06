package com.tjxt.tjtrade.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 * 订单
 * </p>
 *
 * <p>表结构依据 {@code db/schema.sql} 的 {@code tj_trade.order}（第 2308 行）。
 * 注意 {@code order} 是 MySQL 关键字，因此 {@code @TableName} 必须写成反引号包裹的 {@code `order`}。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName(value = "`order`", autoResultMap = true)
public class Order implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 订单id */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 支付交易流水单号 */
    @TableField
    private Long payOrderNo;

    /** 用户id */
    @TableField
    private Long userId;

    /** 订单状态，1：待支付，2：已支付，3：已关闭，4：已完成，5：已报名，6：已申请退款 */
    @TableField
    private Integer status;

    /** 状态备注 */
    @TableField
    private String message;

    /** 订单总金额，单位分 */
    @TableField
    private Integer totalAmount;

    /** 实付金额，单位分 */
    @TableField
    private Integer realAmount;

    /** 优惠金额，单位分 */
    @TableField
    private Integer discountAmount;

    /** 支付渠道 */
    @TableField
    private String payChannel;

    /**
     * 优惠券id集合，落库为 {@code coupon_ids} json 列。
     * <p>{@code autoResultMap = true} + {@link JacksonTypeHandler} 才能把 json 列反序列化成 List。</p>
     */
    @TableField(typeHandler = JacksonTypeHandler.class)
    private List<Long> couponIds;

    /** 创建订单时间（自动填充） */
    @TableField
    private LocalDateTime createTime;

    /** 支付时间 */
    @TableField
    private LocalDateTime payTime;

    /** 订单关闭时间 */
    @TableField
    private LocalDateTime closeTime;

    /** 订单完成时间，支付后30天 */
    @TableField
    private LocalDateTime finishTime;

    /** 申请退款时间 */
    @TableField
    private LocalDateTime refundTime;

    /** 更新时间（自动填充） */
    @TableField
    private LocalDateTime updateTime;

    /** 创建人（自动填充） */
    @TableField
    private Long creater;

    /** 更新人（自动填充） */
    @TableField
    private Long updater;

    /** 逻辑删除，0：未删除，1：已删除 */
    @TableLogic
    @TableField
    private Integer deleted;
}
