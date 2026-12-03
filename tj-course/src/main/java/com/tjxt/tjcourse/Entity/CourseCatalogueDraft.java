package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.*;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 映射数据库中的课程目录草稿记录。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("course_catalogue_draft")
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class CourseCatalogueDraft implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 设置目录基本信息
     *
     * @param cIndex 目录序号
     * @param name 目录名称
     * @param type 类型
     * @param parentCatalogueId 父目录id
     * @param courseId 课程id
     */
    public void setCataBaseInfo(Integer cIndex, String name, Integer type, Long parentCatalogueId, Long courseId){
        this.cIndex = cIndex;
        this.name = name;
        this.type = type;
        this.parentCatalogueId = parentCatalogueId;
        this.courseId = courseId;
    }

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
     * 目录类型1：章节，2：小节，3：测试
     */
    @TableField
    private Integer type;

    /**
     * 所属章节id，只有小节和测试有该值，章节没有，章节默认为0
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
     * 用于章节排序
     */
    @TableField
    private Integer cIndex;

    /**
     * 以s为单位
     */
    @TableField
    private Integer mediaDuration;

    /**
     * 是否可以修改，上架后的目录位置不能移动
     */
    @TableField
    private Boolean canUpdate;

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
     * {@code tj_course.course_catalogue_draft}，第 933 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '0'}（第 952 行），漏注解不会报 1364，
     * 而是<b>静默落成 0</b>——记不住这份目录草稿是谁建的。注解是填充器的开关：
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
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 953 行），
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
