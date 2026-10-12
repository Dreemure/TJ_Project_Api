package com.tjxt.messageservice.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * <p>
 * 公告消息模板
 * </p>
 */
@Data
@Schema(description = "通知任务的表单实体")
public class NoticeTaskFormDTO {

    @Schema(description = "任务id，新增时无需填写")
    private Long id;
    
    @Schema(description = "任务要发送的通知模板id")
    private Long templateId;

    @Schema(description = "通知点击后的跳转目标业务id（如课程id）。**可为空**：为空表示这条推送点进去不跳转；"
            + "填写时需与 bizType 成对给出")
    private Long bizId;

    @Schema(description = "跳转目标的业务类型（COURSE-课程 / QA-问答 / NOTE-笔记 等）。**可为空**，"
            + "与 bizId 成对出现：只给 id 不给类型时前端无法决定跳去哪一页")
    private String bizType;

    @Schema(description = "任务名称")
    private String name;
    
    @Schema(description = "true-通" + "知所有人;false-通知部分人。默认false")
    private Boolean partial;
    
    @Schema(description = "任务预期执行时间，如果为null，或者小于等于当前时间，则立刻执行")
    private LocalDateTime pushTime;
    
    @Schema(description = "任务重复执行次数上限，0则不重复")
    private Integer maxTimes;
    
    @Schema(description = "任务重复执行时间间隔，单位是分钟")
    private Long interval;
    
    @Schema(description = "任务失效时间")
    private LocalDateTime expireTime;
}

