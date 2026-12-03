package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CourseTeacher;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 * 课程老师关系表草稿 Mapper 接口
 * </p>
 */
public interface CourseTeacherMapper extends BaseMapper<CourseTeacher> {

    /**
     * 删除该课程与教师之间的关联。
     *
     * @param courseId 课程ID
     * @return 数据库操作影响的记录行数
     */
    @Delete("delete from course_teacher where course_id=#{courseId}")
    int deleteByCourseId(@Param("courseId") Long courseId);

}
