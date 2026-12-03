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
 * 映射数据库中的笔记用户记录。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("note_user")
public class NoteUser implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 引用的笔记id
     */
    @TableField
    private Long noteId;

    /**
     * 引用者id
     */
    @TableField
    private Long userId;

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
}

