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
     * 跳转目标的业务id（例如问答id / 笔记id）；系统通知为空。
     *
     * <p><b>为什么加这两个字段</b>：前端点开一条通知后，除了"标记已读"什么也做不了 ——
     * 表里没有任何信息能告诉它"这条通知对应哪个业务对象"。补上 biz_id + biz_type 之后，
     * 前端才能做"点击跳转到对应问答/笔记"。</p>
     *
     * <p><b>两列都必须可空</b>：存量数据（加列之前写入的通知）没有目标；
     * 系统通知/公告本来也没有具体业务对象。用 NOT NULL + 默认值会逼着写入方编一个假 id，
     * 那是比 null 更坏的数据。</p>
     *
     * <p><b>★ 当前写入现状</b>：私信链路（{@code UserInboxServiceImpl#sentMessageToUser}）
     * 会写入发送方在 {@code UserInboxFormDTO} 里传的值；模板通知与公共公告两条链路
     * 已提供带 bizId/bizType 的重载，但当前调用方不传（模板/公告表里没有业务对象），
     * 所以那两条链路写出来的仍为 null。</p>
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

