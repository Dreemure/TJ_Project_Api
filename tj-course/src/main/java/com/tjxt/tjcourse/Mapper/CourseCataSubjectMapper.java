package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CataIdAndSubScore;
import com.tjxt.tjcourse.Entity.CourseCataSubject;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * <p>
 * 课程-题目关系表草稿 Mapper 接口
 * </p>
 */
public interface CourseCataSubjectMapper extends BaseMapper<CourseCataSubject> {

    /**
     * 批量写入正式目录与题目的关联。
     *
     * @param courseCataSubjects 传入的课程目录subjects
     * @return 该计算或查询得到的数值
     */
    @Insert("<script>insert into course_cata_subject (course_id,cata_id,subject_id) value " +
            "<foreach collection='courseCataSubjects' item='ccs' separator=','>" +
            "(#{ccs.courseId},#{ccs.cataId},#{ccs.subjectId})" +
            "</foreach></script>")
    int batchInsert(@Param("courseCataSubjects") List<CourseCataSubject> courseCataSubjects);

    /**
     * 按课程ID删除课程目录题目。
     *
     * @param courseId 课程ID
     * @return 数据库操作影响的记录行数
     */
    @Delete("delete from course_cata_subject where course_id=#{courseId}")
    int deleteByCourseId(@Param("courseId") Long courseId);

    /**
     * 按课程 ID 查询正式目录的题目分值。
     *
     * @param courseId 课程ID
     * @return 目录ID与sub分值列表
     */
    @Select("select ccs.cata_id as cataId,ccs.subject_id as subjectId, s.score from course_cata_subject ccs " +
            "left join subject s on ccs.subject_id=s.id where ccs.course_id=#{courseId}")
    List<CataIdAndSubScore> queryCataIdAndScoreByCorseId(@Param("courseId") Long courseId);

    /**
     * 按目录ID查询题目ID。
     *
     * @param cataId 目录 ID
     * @return 题目的 ID 集合
     */
    @Select("select subject_id from course_cata_subject where cata_id=#{cataId}")
    List<Long> querySubjectIdByCataId(@Param("cataId") Long cataId);


}
