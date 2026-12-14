package com.tjxt.tjmicroservice.Model.Dto.Aigc;

import lombok.Data;
import lombok.experimental.Accessors;

import java.io.Serial;
import java.io.Serializable;

/**
 * AIGC 返回的单道主观题建议分与参考评语。
 */
@Data
@Accessors(chain = true)
public class SubjectiveGradeSuggestionDTO implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /** 考试作答明细id */
    private Long detailId;

    /** AI 建议得分（0 ~ maxScore） */
    private Integer suggestedScore;

    /** AI 参考评语 */
    private String suggestedComment;
}
