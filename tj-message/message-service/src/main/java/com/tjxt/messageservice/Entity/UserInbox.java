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
 * 用户通知记录
 * </p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName("user_inbox")
public class UserInbox implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户通知id
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 用户id
     */
    @TableField
    private Long userId;

    /**
     * 通知类型：0-系统通知，1-笔记通知，2-问答通知，3-其它通知
     */
    @TableField
    private Integer type;

    /**
     * 通知标题
     */
    @TableField
    private String title;

    /**
     * 通知或私信内容
     */
    @TableField
    private String content;

    /**
     * 通知的跳转目标业务 ID；系统通知可为空。
     * <p>与 bizType、bizExt 一起解释，不能直接当作所有页面的路由 ID。
     */
    @TableField
    private Long bizId;

    /**
     * 跳转目标的业务类型（如 QA / NOTE / COURSE）；系统通知为空。
     *
     * <p>与 {@code biz_id} 成对出现：只给 id 不给类型，前端无法决定跳到哪个页面
     * （同一个 id 在问答和笔记里是两回事，remark 的点赞记录已经踩过这个坑）。</p>
     */
    @TableField
    private String bizType;

    /**
     * 跳转目标的**附加参数**（字符串，可空）。
     *
     * <p><b>为什么需要第三列</b>：{@code bizId} + {@code bizType} 只能表达"跳到一个对象"，
     * 但有些落点需要**两个**值。典型场景：笔记被赞的通知要跳到学习页的对应小节，
     * 而 {@code /learning?id=<课程id>&sectionId=<小节id>} 需要课程 id 与小节 id 同时给出
     * —— 只有 {@code bizId} 装不下第二个值。</p>
     *
     * <p>约定：主 id 放 {@code bizId}，附加参数放这里；怎么解释由 {@code bizType} 决定
     * （前端按类型取用）。绝大多数落点不需要它，保持 NULL。</p>
     */
    @TableField
    private String bizExt;

    /**
     * 来源公告id（{@code public_notice.id}）；为空表示这条不是"拉取公告"产生的。
     *
     * <p><b>★ 为什么需要它</b>：公告拉取的"水位线"必须只统计**确实是公告拉取产生的行**。
     * 旧实现用 {@code publisher=0} 找最新一条当水位，而 {@code publisher=0} 会命中所有系统来源消息
     * （通知任务、以及"有人赞了你的内容"这类事件通知）—— 它们的 push_time 是"现在"，
     * 于是水位被推到当前时间，更早的公告被**永久跳过**。有这一列之后，
     * 水位查询改成 {@code notice_id IS NOT NULL}，与其它来源彻底隔离。</p>
     *
     * <p>私信 / 通知任务 / 事件通知都不写这一列（保持 NULL）。</p>
     */
    @TableField
    private Long noticeId;

    /**
     * 公告是否已读
     */
    @TableField
    private Boolean isRead;

    /**
     * 通知的发送者id，0则代表是系统
     */
    @TableField
    private Long publisher;

    /**
     * 消息推送时间
     */
    @TableField
    private LocalDateTime pushTime;

    /**
     * 过期时间，一旦过期用户端不在展示
     */
    @TableField
    private LocalDateTime expireTime;
}

