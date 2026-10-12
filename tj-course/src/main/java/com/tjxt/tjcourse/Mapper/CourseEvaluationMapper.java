package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CourseEvaluation;

/**
 * 课程评价 Mapper。
 *
 * <p>全部查询都能用 MyBatis-Plus 的 Wrapper 表达（分页、按课程聚合），
 * 所以这里不写自定义 SQL —— 需要统计的地方用 {@code QueryWrapper.select("avg(score) ...")}
 * 交给数据库算，别把整表拉回内存再求平均。</p>
 *
 * @author 虎哥
 */
public interface CourseEvaluationMapper extends BaseMapper<CourseEvaluation> {
}
