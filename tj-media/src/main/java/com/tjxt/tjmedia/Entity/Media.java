package com.tjxt.tjmedia.Entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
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
     * 上传者用户id
     *
     * <p>NULL 表示历史数据或未登录登记（如点播回调先建的行，无法按归属判断，仅员工可删）。</p>
     */
    @TableField
    private Long userId;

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
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：本表（{@code db/schema.sql} 的
     * {@code tj_media.media}，第 1850 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '0'}（第 1862 行），漏注解不会报 1364，
     * 而是<b>静默落成 0</b>——记不住这段媒资是谁上传的。注解是填充器的开关：
     * MP 3.5.x 只在字段带 {@code @TableField(fill = ...)} 时才调用
     * {@code MyBatisAutoFillHandler}（门是 {@code TableInfo.isWithInsertFill()}，
     * 由注解纯推导），没有注解时填充器一次都不执行。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新者
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 1863 行），
     * 于是谁改的也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /**
     * 逻辑删除
     */
    @TableField
    private Integer deleted;
}
