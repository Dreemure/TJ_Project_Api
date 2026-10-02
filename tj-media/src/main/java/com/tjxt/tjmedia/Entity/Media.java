package com.tjxt.tjmedia.Entity;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjmedia.Enums.FileStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 媒资表，主要是视频文件
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("media")
public class Media implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id")
    private Long id;

    /**
     * 文件在云端的唯一标示，例如：387702302659783576
     */
    @TableField
    private String fileId;

    /**
     * 文件名称
     */
    @TableField
    private String filename;

    /**
     * 媒体播放地址
     */
    @TableField
    private String mediaUrl;

    /**
     * 媒体封面地址
     */
    @TableField
    private String coverUrl;

    /**
     * 视频时长，单位秒
     */
    @TableField
    private Float duration;

    /**
     * 请求id
     */
    @TableField
    private String requestId;

    /**
     * 状态：1-上传中，2-已上传
     */
    @TableField
    private FileStatus status;

    /**
     * 媒资大小，单位字节
     */
    @TableField
    private Long size;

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

    /**
     * 创建者
     */
    @TableField
    private Long creater;

    /**
     * 更新者
     */
    @TableField
    private Long updater;

    /**
     * 逻辑删除
     */
    @TableField
    private Integer deleted;
}
