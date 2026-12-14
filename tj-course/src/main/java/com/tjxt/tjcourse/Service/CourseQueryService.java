package com.tjxt.tjcourse.Service;

import com.tjxt.tjcommon.Cqrs.QueryService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcourse.Model.Dto.CoursePageQuery;
import com.tjxt.tjcourse.Model.Vo.CoursePageVO;
import com.tjxt.tjcourse.Model.Vo.CourseStatsVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;

/** 课程读模型入口。 */
public interface CourseQueryService extends QueryService {

    /**
     * 查询管理端课程分页数据。
     *
     * @param query 查询条件
     * @return 课程分页 DTO
     */
    PageDTO<CoursePageVO> queryPage(CoursePageQuery query);

    /**
     * 校验正式课程和草稿课程是否存在同名记录。
     *
     * @param name 课程名称
     * @param id 当前课程 id，可为空
     * @return 名称占用结果
     */
    NameExistVO checkName(String name, Long id);

    /**
     * 统计管理端课程各状态数量。
     *
     * @return 课程各状态数量汇总
     */
    CourseStatsVO queryStats();
}
