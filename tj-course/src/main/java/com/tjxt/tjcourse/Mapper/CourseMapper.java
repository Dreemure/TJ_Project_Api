package com.tjxt.tjcourse.Mapper;


import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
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

    /**
     * 从正式课程表读取完整 ID 集合，用于初始化布隆过滤器。
     *
     * @return ID列表布隆过滤器的 ID 集合
     */
    @InterceptorIgnore(illegalSql = "true")
    @Select("SELECT id FROM course")
    List<Long> listIdsForBloomFilter();


    /**
     * 将 Redis 汇总出的浏览量增量累加到课程表。
     *
     * @param courseId 课程 ID
     * @param delta 本批次待累加的浏览量
     * @return 更新的记录数，没有有效课程匹配时为 {@code 0}
     */
    @Update("UPDATE course SET view_count = view_count + #{delta} WHERE id = #{courseId} AND deleted = 0")
    int incrementViewCount(@Param("courseId") Long courseId, @Param("delta") Long delta);

    /**
     * 评分由评价服务汇总，独立于课程内容版本。
     *
     * @param courseId 课程 ID
     * @param score 传入的分值
     * @return 数据库操作影响的记录行数
     */
    @Update("UPDATE course SET score = #{score} WHERE id = #{courseId} AND deleted = 0")
    int updateEvaluationScore(@Param("courseId") Long courseId, @Param("score") int score);

    /**
     * 登记已处理的 Redis 浏览量批次。
     *
     * <p>批次号是 Redis 生成的唯一值。重复执行时返回 0，调用方可以安全地跳过课程表更新，
     * 从而覆盖“数据库已提交、Redis 确认尚未完成”这一崩溃窗口。</p>
     * @param batchId 批次标识，同一批次重试时沿用
     * @param courseId 课程 ID
     * @param delta 本批次待累加的浏览量
     * @return 数据库操作影响的记录行数
     */
    @Insert("INSERT IGNORE INTO course_view_flush_log (batch_id, course_id, delta) " +
            "VALUES (#{batchId}, #{courseId}, #{delta})")
    int insertViewFlushLog(@Param("batchId") String batchId,
                           @Param("courseId") Long courseId,
                           @Param("delta") Long delta);

    /**
     * 统计与给定名称相同的课程。
     *
     * @param name 传入的名称
     * @return 相同名称的统计值
     */
    @Select("select count(1) from course where name = #{name}")
    int countSameName(@Param("name") String name);

    /**
     * 重新上架时只更新可编辑字段，保留累计浏览量和评价得分。
     *
     * @param course 传入的课程
     * @param expectedVersion 传入的expected版本
     * @return 数据库操作影响的记录行数
     */
    @Update("""
            UPDATE course
            SET cover_url = #{course.coverUrl}, purchase_end_time = #{course.purchaseEndTime},
                step = #{course.step}, media_duration = #{course.mediaDuration},
                section_num = #{course.sectionNum}, publish_time = #{course.publishTime},
                status = #{course.status}, publish_times = #{course.publishTimes},
                updater = #{course.updater}, version = #{course.version}
            WHERE id = #{course.id} AND version = #{expectedVersion} AND deleted = 0
            """)
    int updatePublishedCourse(@Param("course") Course course, @Param("expectedVersion") Integer expectedVersion);

    /**
     * 批量查询老师所负责的课程数量
     * @param teacherIds 需要统计授课课程数的教师 ID 列表
     * @return 按授课教师 ID 分组统计的非草稿课程数
     */
    @Select("<script>SELECT ct.teacher_id as id,count(*) as num " +
            " from course c LEFT JOIN course_teacher ct on c.id=ct.course_id " +
            "where c.status!=1 and c.deleted=0 and ct.teacher_id in (<foreach collection='teacherIds' " +
            "item='teacherId' separator=','>#{teacherId}</foreach>)" +
            " GROUP BY ct.teacher_id</script>")
    List<IdAndNumDTO> countCourseNumOfTeacher(@Param("teacherIds")List<Long> teacherIds);

    /**
     * 查询已关联课程的分类 ID。
     *
     * @return category3列表
     */
    @Select("select distinct first_cate_id as 'firstCateId',second_cate_id as 'secondCateId'," +
            "third_cate_id as 'thirdCateId' from course where status=2")
    List<Category3PO> queryCategoryIdWithCourse();
}

