package com.tjxt.tjlearning.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjlearning.Enums.LessonStatus;
import com.tjxt.tjlearning.Enums.PlanStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 学生课程表
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("learning_lesson")
public class LearningLesson implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 学员id
     */
    @TableField
    private Long userId;

    /**
     * 课程id
     */
    @TableField
    private Long courseId;

    /**
     * 课程状态，0-未学习，1-学习中，2-已学完，3-已失效
     */
    @TableField
    private LessonStatus status;

    /**
     * 每周学习频率，每周3天，每天2节，则频率为6
     */
    @TableField
    private Integer weekFreq;

    /**
     * 学习计划状态，0-没有计划，1-计划进行中
     */
    @TableField
    private PlanStatus planStatus;

    /**
     * 已学习小节数量
     */
    @TableField
    private Integer learnedSections;

    /**
     * 最近一次学习的小节id
     */
    @TableField
    private Long latestSectionId;

    /**
     * 最近一次学习的时间
     */
    @TableField
    private LocalDateTime latestLearnTime;

    /**
     * 创建时间
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 过期时间
     */
    @TableField
    private LocalDateTime expireTime;

    /**
     * 更新时间
     */
    @TableField
    private LocalDateTime updateTime;
}

