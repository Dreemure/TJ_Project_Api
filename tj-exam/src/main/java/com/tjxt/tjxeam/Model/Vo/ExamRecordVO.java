package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * <p>
 * 「我的考试」列表项 VO
 * </p>
 *
 * <p>字段名与 {@code ExamRecord} 一一对应，所以直接用 {@code PageDTO.of(page, ExamRecordVO.class)}
 * 拷贝，不手写逐字段赋值。课程名/小节名来自记录里的冗余字段，列表页不需要回调课程服务。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "我的考试记录")
public class ExamRecordVO implements Serializable {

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

    @Schema(description = "批阅状态：1已出分，2待批阅，3已批阅")
    private Integer status;

    @Schema(description = "批阅完成时间（仅经过人工批阅的记录有值）")
    private LocalDateTime reviewTime;

    @Schema(description = "作答时长（秒）")
    private Integer duration;

    @Schema(description = "交卷时间")
    private LocalDateTime commitTime;

    @Schema(description = "类型：1练习，2考试")
    private Integer examType;
}
