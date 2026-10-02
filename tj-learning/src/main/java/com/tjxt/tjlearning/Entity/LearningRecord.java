package com.tjxt.tjlearning.Entity;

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
 * 学习记录表
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("learning_record")
public class LearningRecord implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 学习记录的id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 对应课表的id
     */
    @TableField
    private Long lessonId;

    /**
     * 对应小节的id
     */
    @TableField
    private Long sectionId;

    /**
     * 用户id
     */
    @TableField
    private Long userId;

    /**
     * 视频的当前观看时间点，单位秒
     */
    @TableField
    private Integer moment;

    /**
     * 是否完成学习，默认false
     */
    @TableField
    private Boolean finished;

    /**
     * 第一次观看时间
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 完成学习的时间
     */
    @TableField
    private LocalDateTime finishTime;

    /**
     * 更新时间（最近一次观看时间）
     */
    @TableField
    private LocalDateTime updateTime;
}

