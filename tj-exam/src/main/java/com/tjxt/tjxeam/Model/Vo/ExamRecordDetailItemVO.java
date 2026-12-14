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
 * 批阅详情中的单题结果 VO
 * </p>
 *
 * <p>字段名与 {@code ExamRecordDetail} 一一对应，直接整表拷贝。
 * {@code options} 这里返回的是字符串数组（与题库 question_detail.options 同构），
 * 而取题接口返回的是 {@code [{key, content}]} —— 两处形状不同是刻意的：
 * 作答阶段前端要按键位渲染单选框，需要 key；批阅阶段是只读回显，
 * 前端按下标就能生成 A/B/C/D，保留原始快照更利于和历史数据对照。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@Schema(description = "批阅详情中的单题结果")
public class ExamRecordDetailItemVO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    @Schema(description = "作答明细id（人工批阅提交时用作定位主键）")
    private Long id;

    @Schema(description = "题目id")
    private Long questionId;

    @Schema(description = "题干快照")
    private String questionName;

    @Schema(description = "题目类型，1单选 2多选 3不定向 4判断 5主观")
    private Integer questionType;

    @Schema(description = "选项快照，json数组（字符串数组，按下标生成 A/B/C/D）")
    private List<String> options;

    @Schema(description = "用户答案，多选逗号分隔；判断题可能是 1/2 或 true/false（原样保存）")
    private String answer;

    @Schema(description = "正确答案，多选逗号分隔；判断题 1：正确，其他：错误")
    private String correctAnswer;

    @Schema(description = "答案解析快照")
    private String analysis;

    @Schema(description = "本题得分")
    private Integer score;

    @Schema(description = "本题满分快照")
    private Integer maxScore;

    @Schema(description = "是否正确；主观题待人工批阅时为 null，已批阅时以得分率 >= 60% 判定")
    private Boolean isCorrect;

    @Schema(description = "老师批阅评语（仅主观题）")
    private String reviewComment;
}
