package com.tjxt.messageservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 收件箱列表项，包含通知内容、已读状态和可选跳转目标。
 */
@Data
@Schema(description = "用户收件箱消息")
public class UserInboxDTO {

    @Schema(description = "收件箱消息id")
    private Long id;

    @Schema(description = "通知类型：0-系统通知，1-笔记通知，2-问答通知，3-其它通知，4-私信")
    private Integer type;

    @Schema(description = "通知标题")
    private String title;

    @Schema(description = "通知或私信内容")
    private String content;

    @Schema(description = "跳转目标的业务id（问答id/笔记id/课程id 等）。**可能为空**：建通知任务时没填目标"
            + "的推送、以及加列之前的存量消息都没有业务目标。有值的链路：私信（发送方传入）、"
            + "定时推送的通知任务（notice_task.biz_id）、「通知所有人」的公告（public_notice.biz_id）、"
            + "事件驱动通知（如「有人赞了你的内容」）。"
            + "前端必须按「有值才跳转」处理：bizId 与 bizType 同时有值才渲染成可点击项。")
    private Long bizId;

    @Schema(description = "跳转目标的业务类型（QA-问答 / NOTE-笔记 / COURSE-课程 等）。**可能为空**，"
            + "与 bizId 成对出现、成对判断：只给 id 不给类型时前端无法决定跳去哪一页。"
            + "前端必须按「有值才跳转」处理。")
    private String bizType;

    /**
     * 跳转目标的**附加参数**（字符串，可空）。
     *
     * <p>为什么需要第三列：bizId + bizType 只能表达「跳到一个对象」，但有些落点需要**两个**值。
     * 典型是笔记被赞的通知要跳到学习页的对应小节，而 `/learning?id=<课程id>&sectionId=<小节id>`
     * 需要课程 id 与小节 id 同时给出 —— 只有 bizId 装不下第二个值。</p>
     *
     * <p>约定：主 id 放 bizId，附加参数放这里；怎么解释由 bizType 决定（前端按类型取用）。</p>
     */
    @Schema(description = "跳转目标的附加参数（如 LEARNING 落点需要的小节id）。**可能为空**，"
            + "为空表示该落点不需要附加参数。")
    private String bizExt;

    @Schema(description = "是否已读：false-未读，true-已读（对应表字段 is_read）")
    private Boolean read;

    @Schema(description = "消息推送时间（对应表字段 push_time，按前端契约叫 createTime）")
    private LocalDateTime createTime;

    @Schema(description = "发送者昵称：publisher=0（系统）时为固定文案「系统」；用户服务查不到时为空")
    private String senderName;

    @Schema(description = "发送者头像：publisher=0（系统）时为空；用户服务查不到时为空")
    private String senderIcon;
}
