package com.tjxt.tjcourse.Model.Vo;

import java.time.LocalDateTime;

/**
 * 封装接口返回的课程评价回复数据。
 */
public record CourseEvaluationReplyVO(
        Long id,
        Long parentId,
        String userName,
        String replyToName,
        String content,
        LocalDateTime createTime
) {
}
