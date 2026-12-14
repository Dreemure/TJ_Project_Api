package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 教师端主观题批阅列表项 VO。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "主观题批阅列表项")
public class ExamReviewRecordVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "考试记录id")
    private Long id;

    @Schema(description = "学员id")
    private Long userId;

    @Schema(description = "学员姓名（用户服务不可用时为 null）")
    private String userName;

    @Schema(description = "课程id")
    private Long courseId;

    @Schema(description = "课程名称")
    private String courseName;

    @Schema(description = "小节id")
    private Long sectionId;

    @Schema(description = "小节名称")
    private String sectionName;

    @Schema(description = "考试/测试名称")
    private String examName;

    @Schema(description = "类型：1练习，2考试")
    private Integer examType;

    @Schema(description = "当前得分（待批阅时为客观题得分，已批阅时为最终总分）")
    private Integer score;

    @Schema(description = "试卷总分")
    private Integer totalScore;

    @Schema(description = "是否通过；待批阅时为 null")
    private Boolean passed;

    @Schema(description = "批阅状态：2待批阅，3已批阅")
    private Integer status;

    @Schema(description = "本卷主观题数量")
    private Integer subjectiveCount;

    @Schema(description = "交卷时间")
    private LocalDateTime commitTime;

    @Schema(description = "批阅人id")
    private Long reviewerId;

    @Schema(description = "批阅完成时间")
    private LocalDateTime reviewTime;
}
