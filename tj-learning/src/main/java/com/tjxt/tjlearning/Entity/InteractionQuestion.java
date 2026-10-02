package com.tjxt.tjlearning.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.tjxt.tjlearning.Enums.QuestionStatus;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 互动提问的问题表
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("interaction_question")
public class InteractionQuestion implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键，互动问题的id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 互动问题的标题
     */
    @TableField
    private String title;

    /**
     * 问题描述信息
     */
    @TableField
    private String description;

    /**
     * 所属课程id
     */
    @TableField
    private Long courseId;

    /**
     * 所属课程章id
     */
    @TableField
    private Long chapterId;

    /**
     * 所属课程节id
     */
    @TableField
    private Long sectionId;

    /**
     * 提问学员id
     */
    @TableField
    private Long userId;

    /**
     * 最新的一个回答的id
     */
    @TableField
    private Long latestAnswerId;

    /**
     * 问题下的回答数量
     */
    @TableField
    private Integer answerTimes;

    /**
     * 是否匿名，默认false
     */
    @TableField
    private Boolean anonymity;

    /**
     * 是否被隐藏，默认false
     */
    @TableField
    private Boolean hidden;

    /**
     * 管理端问题状态：0-未查看，1-已查看
     */
    @TableField
    private QuestionStatus status;

    /**
     * 提问时间
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    @TableField
    private LocalDateTime updateTime;
}
