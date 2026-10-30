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
 * 作答中的题目 VO（取题接口返回）
 * </p>
 *
 * <p><b>这个 VO 里没有正确答案</b>：{@code answer} 字段刻意不存在，{@code analysis}
 * 也固定为 null。练习/考试是作答中的状态，一旦把正确答案或解析带下去，前端 F12 就能看到，
 * 判分也就没有意义了。正确答案只在交卷后的批阅详情（{@link ExamRecordDetailItemVO}）里返回。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "作答中的题目")
public class ExamQuestionVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "题目id")
    private Long id;

    @Schema(description = "题干，可能含 HTML 片段")
    private String name;

    @Schema(description = "题目类型，1：单选题，2：多选题，3：不定向选择题，4：判断题，5：主观题")
    private Integer type;

    @Schema(description = "分值")
    private Integer score;

    @Schema(description = "选项，key 为 A/B/C/D；判断题与主观题为空数组")
    private List<ExamOptionVO> options;

    @Schema(description = "答案解析，作答阶段恒为 null（防泄题），交卷后在批阅详情里返回")
    private String analysis;
}
