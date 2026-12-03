package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CourseDraft;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 草稿课程 Mapper 接口
 * </p>
 */
public interface CourseDraftMapper extends BaseMapper<CourseDraft> {

    String COLUMNS = "id, name, course_type, cover_url, first_cate_id, second_cate_id, third_cate_id, free, price, template_type, template_url, status, purchase_start_time, purchase_end_time, step, media_duration,valid_duration, section_num, dep_id, create_time, update_time, creater, updater,score,publish_time,version";

    /**
     * 从已发布课程复制基础信息到课程草稿。
     *
     * @param id 课程草稿 ID
     * @return 数据库操作影响的记录行数
     */
    @Insert("insert into course_draft(" + COLUMNS + ",can_update) (select " + COLUMNS + ",0 from course where id=#{id} )")
    int insertFromCourse(@Param("id") Long id);

    /**
     * 批量查询老师所负责的课程数量
     * @param teacherIds 需要统计负责的草稿课程数的教师 ID 列表
     * @return 按授课教师 ID 分组统计的草稿课程数
     */
    @Select("<script>SELECT ct.teacher_id as id,count(*) as num " +
            " from course_draft c LEFT JOIN course_teacher_draft ct on c.id=ct.course_id " +
            "where c.status=1 and c.deleted=0 and ct.teacher_id in (<foreach collection='teacherIds' " +
            "item='teacherId' separator=','>#{teacherId}</foreach>)" +
            " GROUP BY ct.teacher_id</script>")
    List<IdAndNumDTO> countCourseNumOfTeacher(@Param("teacherIds") List<Long> teacherIds);

    /**
     * 统计同名草稿，可排除正在修改的那一条记录。
     *
     * @param name 要精确匹配的课程草稿名称
     * @param id 需要排除的当前草稿 ID，创建时可传 {@code null}
     * @return 排除指定 ID 后，名称相同且未删除的草稿记录数
     */
    @Select("<script>select count(*) from course_draft where <if test='id!=null'> id !=#{id} and </if> name=#{name} and deleted=0 </script>")
    int countByNameAndId(@Param("name") String name, @Param("id") Long id);
}

