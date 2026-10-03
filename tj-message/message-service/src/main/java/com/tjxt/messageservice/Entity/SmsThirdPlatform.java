package com.tjxt.messageservice.Entity;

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
     */
    @TableField
    private Long creater;

    /**
     * 更新人
     */
    @TableField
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

