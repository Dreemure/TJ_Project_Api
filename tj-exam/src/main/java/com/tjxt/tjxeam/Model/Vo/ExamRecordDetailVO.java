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
 * <p>
 * 考试记录批阅详情 VO
 * </p>
 *
 * <p>头部字段与列表项一致（同一份记录），额外带 {@code details} 逐题结果。
 * 交卷后 {@code details} 才可能有数据：未交卷的记录还没有明细，返回空数组而不是报错，
 * 这样前端不必为「作答中」单独写一个分支。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "考试记录批阅详情")
public class ExamRecordDetailVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "考试记录id")
    private Long id;

    @Schema(description = "考试/测试名称")
    private String examName;

    @Schema(description = "课程名称")
    private String courseName;

    @Schema(description = "小节名称")
    private String sectionName;

    @Schema(description = "得分")
    private Integer score;

    @Schema(description = "总分")
    private Integer totalScore;

    @Schema(description = "是否通过；待人工批阅时为 null")
    private Boolean passed;

    @Schema(description = "批阅状态：0作答中，1已出分，2待批阅，3已批阅")
    private Integer status;

    @Schema(description = "批阅完成时间（仅经过人工批阅的记录有值）")
    private LocalDateTime reviewTime;

    @Schema(description = "作答时长（秒）")
    private Integer duration;

    @Schema(description = "交卷时间")
    private LocalDateTime commitTime;

    @Schema(description = "逐题批阅结果，按试卷顺序；未交卷时为空数组")
    private List<ExamRecordDetailItemVO> details;
}
