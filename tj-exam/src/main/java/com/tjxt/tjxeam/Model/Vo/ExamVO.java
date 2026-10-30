package com.tjxt.tjxeam.Model.Vo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.util.List;

/**
 * <p>
 * 取题（开始练习/考试）返回 VO
 * </p>
 *
 * <p><b>{@code examId} 的语义</b>：它是 exam_record 的主键，即「本次作答」的记录id，
 * 交卷时前端要原样回传（提交接口的 {@code id}）。语义有两种可能——复用未交卷记录或
 * 每次新建，本实现选择<b>复用</b>，理由见 {@code ExamRecordServiceImpl#getExam}。</p>
 *
 * <p>{@code examId} 为 null 表示本次没有可答的题（小节没配题）：这种记录永远交不了卷，
 * 所以不建记录，前端直接走「暂无练习题目」的空状态。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "取题结果")
public class ExamVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "考试记录id（提交答案时回传）；无题可答时为 null")
    private Long examId;

    @Schema(description = "题目列表，按小节配置的顺序")
    private List<ExamQuestionVO> questions;
}
