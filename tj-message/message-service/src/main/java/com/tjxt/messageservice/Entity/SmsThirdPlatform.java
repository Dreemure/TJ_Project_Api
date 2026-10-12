package com.tjxt.messageservice.Entity;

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
 * 第三方云通讯平台
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("sms_third_platform")
public class SmsThirdPlatform implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 短信平台id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 短信平台名称
     */
    @TableField
    private String name;

    /**
     * 短信平台代码，例如：ali
     */
    @TableField
    private String code;

    /**
     * 数字越小优先级越高，最小为0
     */
    @TableField
    private Integer priority;

    /**
     * 短信平台状态：0-禁用，1-启用
     */
    @TableField
    private Integer status;

    /**
     * 创建人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：MP 3.5.x 只在字段上有
     * {@code @TableField(fill = ...)} 时才会调用 {@code MyBatisAutoFillHandler}；
     * 而本表的 {@code creater} 是 {@code bigint NOT NULL} 且无默认值，
     * 漏了注解插入会直接报 {@code 1364 Field 'creater' doesn't have a default value}。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有注解填充器不会执行
     * （原因同上），而 {@code updater} 同样是 {@code bigint NOT NULL} 无默认值。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;


    /**
     * 创建时间
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    @TableField
    private LocalDateTime updateTime;
}

