package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 教师端单份试卷批阅详情 VO。
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "教师端试卷批阅详情")
public class ExamReviewDetailVO implements Serializable {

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

    @Schema(description = "当前得分")
    private Integer score;

    @Schema(description = "试卷总分")
    private Integer totalScore;

    @Schema(description = "是否通过；待批阅时为 null")
    private Boolean passed;

    @Schema(description = "批阅状态：1已出分，2待批阅，3已批阅")
    private Integer status;

    @Schema(description = "作答时长（秒）")
    private Integer duration;

    @Schema(description = "交卷时间")
    private LocalDateTime commitTime;

    @Schema(description = "批阅人id")
    private Long reviewerId;

    @Schema(description = "批阅完成时间")
    private LocalDateTime reviewTime;

    @Schema(description = "逐题明细（含客观题与主观题，主观题可通过 detailId 进行打分）")
    private List<ExamRecordDetailItemVO> details;
}
