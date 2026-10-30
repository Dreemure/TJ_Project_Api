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
 * 互动问题的回答或评论
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("interaction_reply")
public class InteractionReply implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 互动问题的回答id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 互动问题问题id
     */
    @TableField
    private Long questionId;

    /**
     * 回复的上级回答id
     */
    @TableField
    private Long answerId;

    /**
     * 回答者id
     */
    @TableField
    private Long userId;

    /**
     * 回答内容
     */
    @TableField
    private String content;

    /**
     * 回复的目标用户id
     */
    @TableField
    private Long targetUserId;

    /**
     * 回复的目标回复id
     */
    @TableField
    private Long targetReplyId;

    /**
     * 评论数量
     */
    @TableField
    private Integer replyTimes;

    /**
     * 点赞数量。
     *
     * <p><b>★ 出参已经不用它了（本次变更）</b>：它仍由 MQ 异步回写
     * （remark 的 {@code LikedTimesCheckJob} → {@code LikeTimesChangeListener}），
     * 属于"有秒级延迟的冗余字段"；{@code ReplyVO#likedTimes} 现在改为实时调用
     * remark 的 {@code GetLikedTimes} 取值，本列只作为历史数据/兜底保留，不再作为接口数据来源。
     * 保留该字段（而不是删除/改列）是为了不动 {@code db/schema.sql} 与消费端。</p>
     */
    @TableField
    private Integer likedTimes;

    /**
     * 是否被隐藏，默认false
     */
    @TableField
    private Boolean hidden;

    /**
     * 是否匿名，默认false
     */
    @TableField
    private Boolean anonymity;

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
