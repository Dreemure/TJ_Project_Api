package com.tjxt.tjlearning.Model.Dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 笔记信息。
 */
@Data
@Schema(description = "笔记信息")
public class NoteFormDTO {

    @Schema(description = "笔记内容")
    private Long id;

    @NotNull(message = "笔记内容不能为空")
    @Schema(description = "笔记内容")
    private String content;

    @NotNull(message = "笔记时间不能为空")
    @Schema(description = "记录笔记时的视频播放时间，单位秒")
    private Integer noteMoment;

    @NotNull(message = "隐私标记不能为空")
    @Schema(description = "是否是隐私笔记，默认false")
    private Boolean isPrivate;

    @NotNull(message = "课程id不能为空")
    @Schema(description = "课程id")
    private Long courseId;

    @NotNull(message = "章id不能为空")
    @Schema(description = "章id")
    private Long chapterId;

    @NotNull(message = "节id不能为空")
    @Schema(description = "小节id")
    private Long sectionId;

}
