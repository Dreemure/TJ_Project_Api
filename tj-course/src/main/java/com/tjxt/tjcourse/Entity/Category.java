package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.annotation.*;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 课程分类
 * </p>
 *
 */
@Data
@EqualsAndHashCode(callSuper = false) // 自动生成 equals 和 hashCode，只按当前类的字段比较，不带上父类字段(true为带上)
@Accessors(chain = true) // 让 Lombok 生成的 setter 返回 this，从而可以连续调用多个 setter，写出链式赋值代码
@TableName(value = "category")
public class Category implements Serializable { // Serializable是一个空接口，用来标记“这个类的对象可以被序列化”

    @Serial // 序列化版本号
    private static final long serialVersionUID = 1L;

    /**
     * 课程分类id
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 分类名称
     */
    @TableField
    private String name;

    /**
     * 父分类id，一级分类父id为0
     */
    @TableField
    private Long parentId;

    /**
     * 分类级别，1,2,3：代表一级分类，二级分类，三级分类
     */
    @TableField
    private Integer level;

    /**
     * 同级目录优先级，数字越小优先级越高，可以重复
     */
    @TableField
    private Integer priority;

    /**
     * 课程分类状态，1：正常，0：禁用
     */
    @TableField
    private Integer status;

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
     * {@code tj_course.category}，第 318 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '0'}（第 327 行），漏注解不会报 1364，
     * 而是<b>静默落成 0</b>——记不住这个分类是谁建的。注解是填充器的开关：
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
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '0'}（schema 第 328 行），
     * 于是谁改的也记不住。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;

    @TableLogic // 逻辑删除标记。删除变更新，查询自动过滤已删除数据
    private Integer deleted;

}
