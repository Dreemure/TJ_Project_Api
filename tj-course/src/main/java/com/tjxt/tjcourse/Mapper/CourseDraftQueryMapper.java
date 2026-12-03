package com.tjxt.tjcourse.Mapper;

import com.tjxt.tjcourse.Model.Query.CourseCategoryCountRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/** 草稿课程只读 Mapper，不继承 MyBatis-Plus BaseMapper。 */
public interface CourseDraftQueryMapper {

    /**
     * 按名称统计课程草稿查询。
     *
     * @param name 传入的名称
     * @param id 课程草稿查询 ID
     * @return 课程草稿查询的统计值
     */
    int countByName(@Param("name") String name, @Param("id") Long id);

    /**
     * 统计指定分类下的草稿课程数量。
     *
     * @return 课程分类数量row列表
     */
    List<CourseCategoryCountRow> countCourseNumOfCategory();
}
