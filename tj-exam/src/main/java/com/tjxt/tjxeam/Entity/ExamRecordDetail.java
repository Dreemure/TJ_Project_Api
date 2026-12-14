package com.tjxt.tjxeam.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.Fastjson2TypeHandler;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 * 考试作答明细：一条记录对应多道题的作答
 * </p>
 *
 * <p><b>为什么题干/选项/答案/解析都要存快照</b>：批阅详情要回答的是「当时考的是什么」。
 * 题库里的题目随时可能被老师改（甚至删），如果详情页现查题库，历史成绩单就会跟着变，
 * 学员会看到「我明明答对了怎么判错」。所以交卷时把题目内容一并快照下来。</p>
 */
@Data
@EqualsAndHashCode(callSuper = false)
@Accessors(chain = true)
@TableName(value = "exam_record_detail", autoResultMap = true)
public class ExamRecordDetail implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 主键id（DB 自增）
     */
    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    /**
     * 考试记录id
     */
    @TableField
    private Long recordId;

    /**
     * 题目id
     */
    @TableField
    private Long questionId;

    /**
     * 题干（冗余快照，详情页直接展示）
     */
    @TableField
    private String questionName;

    /**
     * 题目类型，1单选 2多选 3不定向 4判断 5主观
     * <p>与 {@code question.type} 一致：判分用的是题库里的类型，不信前端回传的 questionType。</p>
     */
    @TableField
    private Integer questionType;

    /**
     * 选项快照，json数组
     * <p>与 {@link QuestionDetail#getOptions()} 同一套 typeHandler：DB 里是 json 字符串数组，
     * 实体里是 {@code List<String>}，详情接口原样返回，前端按下标生成 A/B/C/D。</p>
     */
    @TableField(typeHandler = Fastjson2TypeHandler.class)
    private List<String> options;

    /**
     * 用户答案，多选逗号分隔（原样保存，便于排查前端传参问题）
     */
    @TableField
    private String answer;

    /**
     * 正确答案，多选逗号分隔；判断题 1：代表正确，其他代表错误
     */
    @TableField
    private String correctAnswer;

    /**
     * 答案解析快照
     */
    @TableField
    private String analysis;

    /**
     * 本题得分
     */
    @TableField
    private Integer score;

    /**
     * 本题满分快照（人工批阅时校验给分上限，避免题库事后改分影响历史试卷）
     */
    @TableField
    private Integer maxScore;

    /**
     * 是否正确：0否，1是；null=主观题待人工批阅
     * <p>字段名 {@code isCorrect} 必须显式指定列名 {@code is_correct}：MyBatis-Plus 对
     * {@code isXxx} 形式的布尔属性有额外的命名处理，写死列名可以避免映射到别的列上。</p>
     */
    @TableField("is_correct")
    private Boolean isCorrect;

    /**
     * 批阅评语（仅主观题人工批阅时填写）
     */
    @TableField
    private String reviewComment;

    /**
     * 创建时间
     */
    @TableField
    private LocalDateTime createTime;
}
