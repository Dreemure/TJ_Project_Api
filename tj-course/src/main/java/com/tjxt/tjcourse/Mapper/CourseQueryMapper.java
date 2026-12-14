package com.tjxt.tjcourse.Mapper;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Query.CoursePageRow;
import com.tjxt.tjcourse.Model.Vo.CourseStatsVO;
import org.apache.ibatis.annotations.Param;

/**
 * 课程读模型 Mapper。
 *
 * <p>只声明查询，不继承 BaseMapper，也不暴露写入方法。</p>
 */
public interface CourseQueryMapper {

    /**
     * 按名称统计已发布课程。
     *
     * @param name 传入的名称
     * @param id 课程查询 ID
     * @return 已发布的统计值
     */
    int countPublishedByName(@Param("name") String name, @Param("id") Long id);

    /**
     * 按筛选条件分页读取已发布课程。
     *
     * @param page 分页参数或已查出的分页对象
     * @param query 分页和筛选条件
     * @return 课程投影记录的分页结果
     */
    Page<CoursePageRow> selectPublishedPage(Page<CoursePageRow> page,
                                            @Param("query") CoursePageQuery query);

    /**
     * 按筛选条件分页读取课程草稿。
     *
     * @param page 分页参数或已查出的分页对象
     * @param query 分页和筛选条件
     * @return 课程投影记录的分页结果
     */
    Page<CoursePageRow> selectDraftPage(Page<CoursePageRow> page,
                                        @Param("query") CoursePageQuery query);

    /**
     * 按课程四态聚合统计各状态数量（待上架/已下架读草稿表，已上架/已完结读正式表）。
     *
     * @return 课程各状态数量统计
     */
    CourseStatsVO selectCourseStats();
}
