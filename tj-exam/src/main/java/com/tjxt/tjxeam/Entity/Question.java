package com.tjxt.tjxeam.Entity;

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
     */
    @TableField
    private Long creater;

    /**
     * 更新人
     */
    @TableField
    private Long updater;
}
