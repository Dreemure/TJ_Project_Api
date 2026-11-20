package com.tjxt.tjcourse.Model.Vo;

import java.time.LocalDateTime;

public record CourseEvaluationReplyVO(
        Long id,
        Long parentId,
        String userName,
        String replyToName,
        String content,
        LocalDateTime createTime
) {
}
