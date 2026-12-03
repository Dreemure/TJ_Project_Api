package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 映射数据库中的课程目录记录。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("course_catalogue")
public class CourseCatalogue implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 课程目录id
     */
    @TableId(value = "id",type = IdType.AUTO)
    private Long id;

    /**
     * 目录名称
     */
    @TableField
    private String name;

    /**
     * 是否支持试看
     */
    @TableField
    private Integer trailer;

    /**
     * 课程id
     */
    @TableField
    private Long courseId;

    /**
     * 目录类型1：章，2：节，3：测试
     */
    @TableField
    private Integer type;

    /**
     * 所属章id，只有小节和测试有该值，章没有，章默认为0
     */
    @TableField
    private Long parentCatalogueId;

    /**
     * 媒资id
     */
    @TableField
    private Long mediaId;

    /**
     * 视频id
     */
    @TableField
    private Long videoId;

    /**
     * 视频名称
     */
    @TableField
    private String videoName;

    /**
     * 直播开始时间
     */
    @TableField
    private LocalDateTime livingStartTime;

    /**
     * 直播结束时间
     */
    @TableField
    private LocalDateTime livingEndTime;

    /**
     * 是否支持回放
     */
    @TableField
    private Integer playBack;

    /**
     * 视频时长，以秒为单位
     */
    @TableField
    private Integer mediaDuration;

    /**
     * 用于章节排序
     */
    @TableField
    private Integer cIndex;

    /**
     * 部门id
     */
    @TableField
    private Long depId;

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
     * 创建人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT}：本表（{@code db/schema.sql} 的
     * {@code tj_course.course_catalogue}，第 735 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '0'}（第 753 行），漏注解不会报 1364，
     * 而是<b>静默落成 0</b>——记不住这个目录是谁建的。注解是填充器的开关：
     * MP 3.5.x 只在字段带 {@code @TableField(fill = ...)} 时才调用
     * {@code MyBatisAutoFillHandler}（门是 {@code TableInfo.isWithInsertFill()}，
     * 由注解纯推导），没有注解时填充器一次都不执行。</p>
     */
    @TableField(fill = FieldFill.INSERT)
    private Long creater;

    /**
     * 更新人
     *
     * <p>必须带 {@code fill = FieldFill.INSERT_UPDATE}：没有它插入/更新都不会填
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 754 行），
     * 于是谁改的也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    /**
     * 逻辑删除
     */
    @TableLogic
    private Integer deleted;

}
