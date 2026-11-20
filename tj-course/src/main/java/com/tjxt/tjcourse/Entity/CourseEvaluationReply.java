package com.tjxt.tjcourse.Entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.experimental.Accessors;

import java.time.LocalDateTime;

@Data
@Accessors(chain = true)
@TableName("course_evaluation_reply")
public class CourseEvaluationReply {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long evaluationId;
    private Long parentId;
    private Long userId;
    private String content;
    private LocalDateTime createTime;
}
