package com.tjxt.tjlearning.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjlearning.Entity.LearningLesson;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * <p>
 * 学生课程表 Mapper 接口
 * </p>
 */
public interface LearningLessonMapper extends BaseMapper<LearningLesson> {

    /**
     * 查询指定范围内的学习计划统计数据。
     *
     * @param userId 用户ID
     * @return 该计算或查询得到的数值
     */
    @Select("""
            SELECT COALESCE(SUM(week_freq), 0)
            FROM learning_lesson
            WHERE user_id = #{userId} AND plan_status = 1 AND status IN (0, 1)
            """)
    Integer queryTotalPlan(@Param("userId") Long userId);
}
