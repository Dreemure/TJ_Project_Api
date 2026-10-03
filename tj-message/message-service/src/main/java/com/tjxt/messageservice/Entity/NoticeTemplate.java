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
 * 通知模板
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("notice_template")
public class NoticeTemplate implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 通知模板id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 通知模板名称
     */
    @TableField
    private String name;

    /**
     * 通知模板代号，例如verify-code
     */
    @TableField
    private String code;

    /**
     * 通知类型：0-系统通知，1-笔记通知，2-问答通知，3-其它通知
     */
    @TableField
    private Integer type;

    /**
     * 模板状态:  0-草稿，1-使用中，2-停用
     */
    @TableField
    private Integer status;

    /**
     * 通知标题
     */
    @TableField
    private String title;

    /**
     * 通知内容模板
     */
    @TableField
    private String content;

    /**
     * 是否包含第三方短信模板，默认false
     */
    @TableField
    private Boolean isSmsTemplate;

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

