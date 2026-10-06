package com.tjxt.payservice.Entity;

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
 * <p>字段与类型依据 {@code db/schema.sql} 第 2117-2131 行的 DDL：
 * id / name / channel_code / channel_priority / channel_icon / status /
 * creater / updater / create_time / update_time。该表<b>没有</b> {@code deleted} 列，
 * 所以不声明逻辑删除字段。</p>
 *
 * <p><b>主键策略</b>：DDL 是 {@code bigint NOT NULL AUTO_INCREMENT}，
 * 老项目也用 {@link IdType#AUTO}，这里的口径一致（对照 {@code PayOrder} 的主键说明）。</p>
 *
 * <p><b>审计字段</b>：{@code creater/updater/create_time/update_time} 由 tj-common 的
 * {@code MyBatisAutoFillHandler} 自动填充，因此<b>不加</b> {@code @TableField(fill = ...)}
 * （加了反而会因为框架不识别具体 fill 时机而与自动填充冲突）。</p>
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
     */
    @TableField
    private Long creater;

    /**
     * 更新人（自动填充）
     */
    @TableField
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
