package com.tjxt.tjmicroservice.Model.Dto.Aigc;

import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * 提交给 AIGC 进行主观题辅助打分的单题入参。
 */
@Data
@Accessors(chain = true)
public class SubjectiveGradeItemDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 考试作答明细id（回传对齐用） */
    private Long detailId;

    /** 题干快照 */
    private String questionName;

    /** 参考答案快照（可能为空） */
    private String referenceAnswer;

    /** 答案解析快照（可能为空） */
    private String analysis;

    /** 学员作答内容 */
    private String studentAnswer;

    /** 本题满分 */
    private Integer maxScore;
}
