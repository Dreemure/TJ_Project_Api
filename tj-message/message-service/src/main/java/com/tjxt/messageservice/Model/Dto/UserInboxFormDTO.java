package com.tjxt.messageservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * <p>
 * 用户通知记录（发送私信的表单）
 * </p>
 *
 * <p><b>跳转目标 {@code bizId}/{@code bizType} 为什么是可空、且刻意不加 {@code @NotNull}</b>：
 * 私信只是"把一段文字塞进对方收件箱"，绝大多数私信没有对应的业务对象
 * （纯文本私信、客服回复等）。强制要求填目标会逼调用方编一个假 id，比留空更坏 ——
 * 前端按"两个字段同时有值才渲染成可点击跳转"处理。</p>
 */
@Data
@Schema(description = "用户私信表单实体")
public class UserInboxFormDTO {

    @Schema(description = "目标用户id")
    private Long userId;

    @Schema(description = "私信内容")
    private String content;

    @Schema(description = "跳转目标的业务id（问答id / 笔记id 等）。**可空**：纯文本私信没有业务目标，"
            + "不传就按「不可跳转」处理；与 bizType 成对使用、成对判断。")
    private Long bizId;

    @Schema(description = "跳转目标的业务类型（QA-问答 / NOTE-笔记 / COURSE-课程 等）。**可空**，"
            + "只给 bizId 不给类型时前端无法决定跳去哪一页，两者必须同时有值才构成有效目标。")
    private String bizType;
}

