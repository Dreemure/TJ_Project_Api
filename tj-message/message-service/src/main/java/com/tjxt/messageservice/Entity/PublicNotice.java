package com.tjxt.messageservice.Entity;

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
 * 公告消息模板
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("public_notice")
public class PublicNotice implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 公告id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 公告类型
     */
    @TableField
    private Integer type;

    /**
     * 通知点击后的跳转目标业务id（如课程id），可为空
     *
     * <p><b>为什么这里也要有 biz_id/biz_type</b>：{@code public_notice} 是「通知所有人」
     * 那条链路的落地表（{@code NoticeTaskServiceImpl#handleTask} 里 {@code partial=false} 时写入），
     * 用户在消息中心拉取公告时由 {@code UserInboxServiceImpl#saveNoticeListToInbox}
     * 复制进 {@code user_inbox}。表里没有这两列，任务上填的跳转目标就会在这一步丢掉，
     * 表现为「部分人」的通知点得进去、「通知所有人」的点不进去。</p>
     *
     * <p>为空表示这条公告不可跳转（前端按「有值才跳」处理）。</p>
     */
    @TableField
    private Long bizId;

    /**
     * 跳转目标的业务类型（如 COURSE / QA / NOTE），可为空
     *
     * <p>必须与 {@link #bizId} 成对使用：只给 id 不给类型，前端无法决定跳向哪一页
     * （同一个 id 在问答和笔记里是两回事）。</p>
     */
    @TableField
    private String bizType;

    /**
     * 公告标题
     */
    @TableField
    private String title;

    /**
     * 公告通知内容，可以存放公告消息模板
     */
    @TableField
    private String content;

    /**
     * 公告预期发送时间
     */
    @TableField
    private LocalDateTime pushTime;

    /**
     * 通知发布时间
     */
    @TableField
    private LocalDateTime createTime;

    /**
     * 通知失效时间
     */
    @TableField
    private LocalDateTime expireTime;
}

