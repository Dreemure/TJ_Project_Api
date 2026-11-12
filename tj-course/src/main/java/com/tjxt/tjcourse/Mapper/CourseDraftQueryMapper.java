package com.tjxt.tjcourse.Mapper;

import com.tjxt.tjcourse.Model.Query.CourseCategoryCountRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 草稿课程只读 Mapper，不继承 MyBatis-Plus BaseMapper。 */
public interface CourseDraftQueryMapper {

    int countByName(@Param("name") String name, @Param("id") Long id);

    List<CourseCategoryCountRow> countCourseNumOfCategory();
}
