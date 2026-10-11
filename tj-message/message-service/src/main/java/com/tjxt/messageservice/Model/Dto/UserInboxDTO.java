package com.tjxt.messageservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * <p>
 * 用户通知记录（收件箱列表项）
 * </p>
 *
 * <p><b>字段名为什么和实体不一样</b>：表 / 实体里是 {@code is_read}（tinyint）与 {@code push_time}，
 * 但前端「消息中心」的契约字段是 {@code read} 与 {@code createTime}。DTO 是给前端看的，
 * 所以这里按契约命名，转换在 {@code UserInboxServiceImpl#toDtoList} 里显式完成
 * （用 {@code BeanUtils.copyBean} 按名字拷贝对不上，不能省这层映射）。</p>
 *
 * <p><b>★ 关于 {@code bizId} / {@code bizType} 的现状（前端必读）</b>：
 * 这两列是本次新加的跳转目标字段。<b>写入方能力已具备，但只有私信链路能真正取到值</b>：
 * <ul>
 *   <li>私信（{@code sentMessageToUser}）：照抄发送方在 {@code UserInboxFormDTO} 里传的
 *       {@code bizId}/{@code bizType}，不传则为 null；</li>
 *   <li>模板通知 / 公共公告（{@code saveNoticeToInbox} / {@code saveNoticeListToInbox}）：
 *       已提供带 bizId/bizType 的重载，但<b>当前调用方不传</b> —— 通知模板表与公告表里
 *       根本没有业务对象可指，硬填就是编数据。所以这两条链路写出来的<b>仍恒为 null</b>。</li>
 * </ul>
 * 前端请一律按"有值才跳转"处理：{@code bizId} 与 {@code bizType} 同时有值才渲染成可点击的跳转，
 * 否则保持"只标已读"的行为。</p>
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

    @Schema(description = "跳转目标的业务id（问答id/笔记id 等）。**可能为空**：系统通知、公告、"
            + "以及本次改动之前写入的存量消息都没有业务目标。现状：私信链路会写入发送方传的值，"
            + "模板通知/公告链路仍恒为 null（表里没有业务对象，当前无调用方传值）。"
            + "前端必须按「有值才跳转」处理：bizId 与 bizType 同时有值才渲染成可点击项。")
    private Long bizId;

    @Schema(description = "跳转目标的业务类型（QA-问答 / NOTE-笔记 / COURSE-课程 等）。**可能为空**，"
            + "与 bizId 成对出现、成对判断：只给 id 不给类型时前端无法决定跳去哪一页；"
            + "模板通知/公告链路目前恒为 null。前端必须按「有值才跳转」处理。")
    private String bizType;

    @Schema(description = "是否已读：false-未读，true-已读（对应表字段 is_read）")
    private Boolean read;

    @Schema(description = "消息推送时间（对应表字段 push_time，按前端契约叫 createTime）")
    private LocalDateTime createTime;

    @Schema(description = "发送者昵称：publisher=0（系统）时为固定文案「系统」；用户服务查不到时为空")
    private String senderName;

    @Schema(description = "发送者头像：publisher=0（系统）时为空；用户服务查不到时为空")
    private String senderIcon;
}
