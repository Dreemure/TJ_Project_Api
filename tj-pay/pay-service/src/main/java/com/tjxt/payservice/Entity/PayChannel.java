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
 * <p>
 * 支付渠道（表 {@code tj_pay.pay_channel}）
 * </p>
 *
 * <p>字段与类型依据 {@code db/schema.sql} 的 DDL：
 * id / name / channel_code / channel_priority / channel_icon / status /
 * creater / updater / create_time / update_time。该表<b>没有</b> {@code deleted} 列，
 * 所以不声明逻辑删除字段。</p>
 *
 * <p><b>主键策略</b>：DDL 是 {@code bigint NOT NULL AUTO_INCREMENT}，
 * 老项目也用 {@link IdType#AUTO}，这里的口径一致（对照 {@code PayOrder} 的主键说明）。</p>
 *
 * <p><b>审计字段</b>：{@code creater/updater} <b>必须</b>带 {@code @TableField(fill = ...)}——
 * MyBatis-Plus 3.5.x 只在字段上有 {@code fill} 注解时才调用 tj-common 的
 * {@code MyBatisAutoFillHandler}（门是 {@code TableInfo.isWithInsertFill()}，由注解推导），
 * 而本表的 {@code creater/updater} 是 {@code bigint NOT NULL} 且<b>没有</b>默认值，
 * 漏注解时 {@code PayChannelServiceImpl#addPayChannel} 会报
 * {@code 1364 Field 'creater' doesn't have a default value}。
 * {@code create_time/update_time} 有 {@code DEFAULT CURRENT_TIMESTAMP}，不写注解也不会报错，
 * 但填充器一旦执行同样会把它们一起填上。</p>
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
