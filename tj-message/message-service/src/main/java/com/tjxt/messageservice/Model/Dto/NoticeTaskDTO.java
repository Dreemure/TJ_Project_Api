package com.tjxt.messageservice.Model.Dto;

import com.tjxt.tjcommon.Model.Dto.BaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * <p>
 * 公告消息模板
 * </p>
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Schema(description = "通知任务")
public class NoticeTaskDTO extends BaseDTO {

    @Schema(description = "任务id，新增时无需填写")
    private Long id;

    @Schema(description = "任务要发送的通知模板id")
    private Long templateId;

    @Schema(description = "通知点击后的跳转目标业务id（如课程id）。**可能为空**：为空表示这条推送不可跳转；"
            + "前端必须按「有值才跳转」处理，且需与 bizType 同时有值")
    private Long bizId;

    @Schema(description = "跳转目标的业务类型（COURSE-课程 / QA-问答 / NOTE-笔记 等）。**可能为空**，"
            + "与 bizId 成对出现、成对判断")
    private String bizType;

    @Schema(description = "任务名称")
    private String name;

    @Schema(description = "true-通知所有人;false-通知部分人。默认false")
    private Boolean partial;

    @Schema(description = "任务预期执行时间")
    private LocalDateTime pushTime;

    @Schema(description = "任务重复执行次数上限，0则不重复")
    private Integer maxTimes;

    @Schema(description = "任务重复执行时间间隔，单位是分钟")
    private Long interval;

    @Schema(description = "任务失效时间")
    private LocalDateTime expireTime;

    @Schema(description = "任务是否已经完成。默认false")
    private Boolean finished;
}
