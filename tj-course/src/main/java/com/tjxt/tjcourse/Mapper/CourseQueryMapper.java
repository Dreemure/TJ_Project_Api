package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Query.CoursePageRow;
import org.apache.ibatis.annotations.Param;

/**
 * 课程读模型 Mapper。
 *
 * <p>只声明查询，不继承 BaseMapper，也不暴露写入方法。</p>
 */
public interface CourseQueryMapper {

    int countPublishedByName(@Param("name") String name, @Param("id") Long id);

    Page<CoursePageRow> selectPublishedPage(Page<CoursePageRow> page,
                                            @Param("query") CoursePageQuery query);

    Page<CoursePageRow> selectDraftPage(Page<CoursePageRow> page,
                                        @Param("query") CoursePageQuery query);
}
