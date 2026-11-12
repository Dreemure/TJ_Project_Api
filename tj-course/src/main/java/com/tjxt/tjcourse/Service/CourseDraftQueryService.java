package com.tjxt.tjcourse.Service;

import com.tjxt.tjcommon.Cqrs.QueryService;
import com.tjxt.tjcourse.Model.Vo.CourseBaseInfoVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseDTO;

import java.util.List;
import java.util.Map;

/** 草稿课程的只读入口。 */
public interface CourseDraftQueryService extends QueryService {

    /**
     * 查询课程基础信息。
     *
     * @param id 课程 id
     * @param see 是否按查看场景读取
     * @return 课程基础信息
     */
    CourseBaseInfoVO getCourseBaseInfo(Long id, Boolean see);

    /**
     * 查询当前草稿版本。
     *
     * @param id 课程 id
     * @return 草稿版本
     */
    Integer getDraftVersion(Long id);

    /**
     * 检查课程是否满足上架条件。
     *
     * @param id 课程 id
     */
    void checkBeforeUpShelf(Long id);

    /**
     * 检查草稿名称是否已被占用。
     *
     * @param name 课程名称
     * @param id 当前课程 id，可为空
     * @return 名称占用结果
     */
    NameExistVO checkName(String name, Long id);

    /**
     * 统计草稿课程的分类数量。
     *
     * @return 分类 id 到课程数量的映射
     */
    Map<Long, Integer> countCourseNumOfCategory();

    /**
     * 查询供搜索服务使用的课程信息。
     *
     * @param id 课程 id
     * @return 课程信息
     */
    CourseDTO getCourseDTOById(Long id);

    /**
     * 查询草稿课程中实际存在的 id。
     *
     * @param idList 待查询的课程 id
     * @return 存在的课程 id
     */
    List<Long> queryExists(List<Long> idList);
}
