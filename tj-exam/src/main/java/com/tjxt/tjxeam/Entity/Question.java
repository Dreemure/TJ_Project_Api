package com.tjxt.tjxeam.Entity;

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
 * 题目
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("question")
public class Question implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 题目id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 题干
     */
    @TableField
    private String name;

    /**
     * 题目类型，1：单选题，2：多选题，3：不定向选择题，4：判断题，5：主观题
     */
    @TableField
    private Integer type;

    /**
     * 1级课程分类id
     */
    @TableField
    private Long cateId1;

    /**
     * 2级课程分类id
     */
    @TableField
    private Long cateId2;

    /**
     * 3级课程分类id
     */
    @TableField
    private Long cateId3;

    /**
     * 难易度，1：简单，2：中等，3：困难
     */
    @TableField
    private Integer difficulty;

    /**
     * 回答正确次数
     */
    @TableField
    private Integer correctTimes;

    /**
     * 回答次数
     */
    @TableField
    private Integer answerTimes;

    /**
     * 分值
     */
    @TableField
    private Integer score;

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
     * {@code tj_exam.question}，第 1630 行）的 {@code creater} 是
     * {@code bigint NOT NULL DEFAULT '1'}（第 1644 行），漏注解不会报 1364，
     * 而是<b>静默落成 1</b>——比落 0 更隐蔽：题库存量数据里"创建人=1"看起来像
     * 一个真实用户（超管），根本看不出这行审计是默认值冒充的。注解是填充器的开关：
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
     * （原因同上），本列 {@code bigint NOT NULL DEFAULT '1'}（schema 第 1645 行），
     * 于是谁改的也记不住、还同样伪装成用户 1。</p>
     */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private Long updater;
}
