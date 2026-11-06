package com.tjxt.tjcourse.Mapper;


import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.Category3PO;
import com.tjxt.tjcourse.Entity.Course;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * <p>
 * 草稿课程 Mapper 接口
 * </p>
 *
 * @since 2022-07-22
 */
public interface CourseMapper extends BaseMapper<Course> {

    /** 将 Redis 汇总出的浏览量增量累加到课程表。 */
    @Update("UPDATE course SET view_count = view_count + #{delta} WHERE id = #{courseId} AND deleted = 0")
    int incrementViewCount(@Param("courseId") Long courseId, @Param("delta") Long delta);

    /**
     * 登记已处理的 Redis 浏览量批次。
     *
     * <p>批次号是 Redis 生成的唯一值。重复执行时返回 0，调用方可以安全地跳过课程表更新，
     * 从而覆盖“数据库已提交、Redis 确认尚未完成”这一崩溃窗口。</p>
     */
    @Insert("INSERT IGNORE INTO course_view_flush_log (batch_id, course_id, delta) " +
            "VALUES (#{batchId}, #{courseId}, #{delta})")
    int insertViewFlushLog(@Param("batchId") String batchId,
                           @Param("courseId") Long courseId,
                           @Param("delta") Long delta);

    @Select("select count(1) from course where name = #{name}")
    int countSameName(@Param("name") String name);

    int updateVariableById(@Param("po") Course course);

    /**
     * 批量查询老师所负责的课程数量
     * @param teacherIds
     * @return
     */
    @Select("<script>SELECT ct.teacher_id as id,count(*) as num " +
            " from course c LEFT JOIN course_teacher ct on c.id=ct.course_id " +
            "where c.status!=1 and c.deleted=0 and ct.teacher_id in (<foreach collection='teacherIds' " +
            "item='teacherId' separator=','>#{teacherId}</foreach>)" +
            " GROUP BY ct.teacher_id</script>")
    List<IdAndNumDTO> countCourseNumOfTeacher(@Param("teacherIds")List<Long> teacherIds);

    @Select("select distinct first_cate_id as 'firstCateId',second_cate_id as 'secondCateId'," +
            "third_cate_id as 'thirdCateId' from course where status=2")
    List<Category3PO> queryCategoryIdWithCourse();
}

