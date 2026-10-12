package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 课程内容，主要是一些大文本
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("course_content_draft")
public class CourseContentDraft implements Serializable {
    private static final long serialVersionUID = 1L;

    /**
     * 课程内容id
     */
    @TableId(value = "id",type = IdType.AUTO)
    private Long id;

    /**
     * 课程介绍
     */
    @TableField
    private String courseIntroduce;

    /**
     * 适用人群
     */
    @TableField
    private String usePeople;

    /**
     * 课程详情
     */
    @TableField
    private String courseDetail;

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
     * {@code tj_course.course_content_draft}，第 1080 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '0'}（第 1088 行），漏注解不会报 1364，
     * 而是<b>静默落成 0</b>——记不住这份内容草稿是谁建的。注解是填充器的开关：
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
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 1089 行），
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
