package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjcourse.Entity.CourseContentDraft;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 * 课程内容，主要是一些大文本 Mapper 接口
 * </p>
 */
public interface CourseContentDraftMapper extends BaseMapper<CourseContentDraft> {

    String COLUMNS ="id,course_introduce,use_people,course_detail,dep_id,create_time,update_time,creater,updater,deleted";

    /**
     * 草稿内容会在再次下架时用同一个课程 ID 重建。
     *
     * @param id 课程内容草稿 ID
     * @return 数据库操作影响的记录行数
     */
    @Delete("delete from course_content_draft where id = #{id}")
    int deleteDraftContent(@Param("id") Long id);

    /**
     * 从已发布课程内容写入草稿内容。
     *
     * @param id 课程内容草稿 ID
     * @return 数据库操作影响的记录行数
     */
    @Insert("insert into course_content_draft (" + COLUMNS +
            ") (select " + COLUMNS + " from course_content where id=#{id})")
    int insertFromCourseContent(@Param("id") Long id);

}

