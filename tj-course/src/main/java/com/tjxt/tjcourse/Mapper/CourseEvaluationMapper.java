package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CourseEvaluation;
import org.apache.ibatis.annotations.Insert;

/** 同一用户和课程的评价以数据库唯一键为准，重复提交更新原评价。 */
public interface CourseEvaluationMapper extends BaseMapper<CourseEvaluation> {
    /**
     * 插入或更新课程评价记录。
     *
     * @param evaluation 传入的评价
     */
    @Insert("""
            INSERT INTO course_evaluation (course_id, user_id, score, content, anonymous)
            VALUES (#{courseId}, #{userId}, #{score}, #{content}, #{anonymous})
            ON DUPLICATE KEY UPDATE score = #{score}, content = #{content}, anonymous = #{anonymous}
            """)
    void upsert(CourseEvaluation evaluation);
}
