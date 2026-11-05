package com.tjxt.payservice.Entity;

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
 * 支付渠道配置，主键由应用分配。
 * <p>保留列名转义和审计字段填充注解；无默认值的操作人字段不能漏填。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("pay_channel")
public class PayChannel implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 支付渠道id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 支付渠道名称（DDL varchar(50) NOT NULL）
     */
    @TableField
    private String name;

    /**
     * 支付渠道编码，用于获取支付实现。
     * <p>取值必须是 {@code com.tjxt.paydomain.Constants.PayChannel} 的枚举名
     * （{@code aliPay}/{@code wxPay}），因为它同时是 {@code IPayService} 实现的 Bean 名。</p>
     */
    @TableField
    private String channelCode;

    /**
     * 渠道优先级，数字越小优先级越高
     */
    @TableField
    private Integer channelPriority;

    /**
     * 渠道图标
     */
    @TableField
    private String channelIcon;

    /**
     * 支付渠道状态，1：使用中，2：停用
     */
    @TableField
    private Integer status;

    /**
     * 创建人（自动填充）
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：没有它 MP 不会调用
     * {@code MyBatisAutoFillHandler}，而本列 {@code bigint NOT NULL} 无默认值，
     * 新增渠道会报 {@code 1364 Field 'creater' doesn't have a default value}。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人（自动填充）
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），而本列同样是 {@code bigint NOT NULL} 无默认值。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /**
     * 创建时间（自动填充）
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间（自动填充）
     */
    @TableField
    private LocalDateTime updateTime;
}
