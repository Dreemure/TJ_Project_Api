package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CataIdAndSubScore;
import com.tjxt.tjcourse.Entity.CourseCataSubjectDraft;
import org.apache.ibatis.annotations.*;

import java.util.List;

/**
 * <p>
 * 课程-题目关系表草稿 Mapper 接口
 * </p>
 */
public interface CourseCataSubjectDraftMapper extends BaseMapper<CourseCataSubjectDraft> {
    /**
     * 批量写入草稿目录与题目的关联。
     *
     * @param courseCataSubjectDrafts 传入的课程目录题目drafts
     * @return 该计算或查询得到的数值
     */
    @Insert("<script>insert into course_cata_subject_draft(course_id,cata_id,subject_id) value " +
            "<foreach collection='pos' item='po' separator=','>(#{po.courseId},#{po.cataId},#{po.subjectId})</foreach></script>")
    int batchInsert(@Param("pos") List<CourseCataSubjectDraft> courseCataSubjectDrafts);

    /**
     * 根据id删除课程对应的题目
     * @param courseId 要删除草稿练习题关联的课程 ID
     * @return 删除的草稿题目关联行数
     */
    @Delete("delete from course_cata_subject_draft where course_id=#{courseId}")
    int deleteByCourseId(@Param("courseId") Long courseId);

    /**
     * 按课程ID读取课程目录题目草稿。
     *
     * @param courseId 课程ID
     * @return 课程目录题目草稿列表
     */
    @Select("select course_id,cata_id,subject_id from course_cata_subject_draft where course_id=#{courseId}")
    List<CourseCataSubjectDraft> getByCourseId(@Param("courseId") Long courseId);

    /**
     * 将已发布课程目录的题目关联复制到草稿。
     *
     * @param courseId 课程ID
     * @return 数据库操作影响的记录行数
     */
    @Insert("insert into course_cata_subject_draft (course_id,cata_id,subject_id) " +
            "(select course_id,cata_id,subject_id from course_cata_subject where course_id=#{courseId})")
    int insertFromCourseCataSubject(@Param("courseId") Long courseId);

    /**
     * 按课程 ID 查询草稿目录的题目分值。
     *
     * @param courseId 课程ID
     * @return 目录ID与sub分值列表
     */
    @Select("select ccs.cata_id as cataId,ccs.subject_id as subjectId, s.score from course_cata_subject_draft ccs " +
            "left join subject s on ccs.subject_id=s.id where ccs.course_id=#{courseId}")
    List<CataIdAndSubScore> queryCataIdAndScoreByCorseId(@Param("courseId") Long courseId);
}
