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
 * 映射数据库中的笔记记录。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("note")
public class Note implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 笔记id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 用户id
     */
    @TableField
    private Long userId;

    /**
     * 课程id
     */
    @TableField
    private Long courseId;

    /**
     * 章id
     */
    @TableField
    private Long chapterId;

    /**
     * 小节id
     */
    @TableField
    private Long sectionId;

    /**
     * 记录笔记时的视频播放时间，单位秒
     */
    @TableField
    private Integer noteMoment;

    /**
     * 笔记内容
     */
    @TableField
    private String content;

    /**
     * 是否是隐私笔记，默认false
     */
    @TableField
    private Boolean isPrivate;

    /**
     * 是否被折叠（隐藏）默认false
     */
    @TableField
    private Boolean hidden;

    /**
     * 被隐藏的原因
     */
    @TableField
    private String hiddenReason;

    /**
     * 笔记作者id
     */
    @TableField
    private Long authorId;

    /**
     * 被采集笔记的id
     */
    @TableField
    private Long gatheredNoteId;

    /**
     * 是否是采集他人的笔记，默认false
     */
    @TableField
    private Boolean isGathered;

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
}
