package com.tjxt.tjcourse.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcourse.Entity.Course;
import com.tjxt.tjcourse.Model.Dto.CourseSimpleInfoListDTO;
import com.tjxt.tjcourse.Model.Vo.CourseAndSectionVO;
import com.tjxt.tjcourse.Model.Vo.NameExistVO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseFullInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Course.SubNumAndCourseNumDTO;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 草稿课程 服务类
 * </p>
 */
public interface ICourseService extends IService<Course> {

    /**
     * 修改课程状态
     *
     * @param id 课程id
     * @param status 课程状态
     * @param version 客户端读取的正式课程版本
     */
    void updateStatus(Long id, Integer status, Integer version);

    /**
     * 按指定 ID读取课程数据。
     *
     * @param id 课程 ID
     * @return 课程
     */
    CourseDTO getCourseDTOById(Long id);

    // 删除课程的写入口已迁到 CourseCommandService（实现类 CourseCommandServiceImpl），
    // 这里不再暴露 delete，避免兼容入口被误当成写模型。

    /**
     * 根据条件查询课程简单信息
     *
     * @param courseSimpleInfoListDTO 课程三级分类列表
     * @return 课程信息列表
     */
    List<CourseSimpleInfoDTO> getSimpleInfoList(CourseSimpleInfoListDTO courseSimpleInfoListDTO);

    /**
     * 查询老师出题数目和课程数目
     * @param teacherIds 老师id
     * @return 老师的出题数量
     */
    List<SubNumAndCourseNumDTO> countSubjectNumAndCourseNumOfTeacher(List<Long> teacherIds);

    /**
     * 课程完结
     * @return 该计算或查询得到的数值
     */
    int courseFinished();

    /**
     * 统计每个分类id所拥有的课程数量
     * @return 分类对应的课程数量
     */
    Map<Long, Integer> countCourseNumOfCategory();

    /**
     * 查询有已上架课程分类的分类id
     * @return 存在上架课程的分类 ID 列表
     */
    List<Long> getCategoryIdListWithCourse();

    /**
     * 统计某个课程分类的课程数量
     *
     * @param categoryId 课程分类id
     * @return 课程数量
     */
    Integer countCourseNumOfCategory(Long categoryId);

    /**
     * 查询课程的详细信息
     * @param id 课程id
     * @param withCatalogue 是否查询目录数据
     * @param withTeachers 是否查询教师数据
     * @return 课程详细信息
     */
    CourseFullInfoDTO getInfoById(Long id, boolean withCatalogue, boolean withTeachers);

    /**
     * 根据课程分类id查询课程列表
     * @param categoryId 课程分类id
     * @param level 课程分类级别
     * @return 指定层级上属于该分类的课程
     */
    List<Course> queryByCategoryIdAndLevel(Long categoryId, Integer level);

    /**
     * 校验名称是否存在，或者被其他课程占用。
     *
     * @param name 课程名称
     * @param id 当前课程名称
     * @deprecated 读侧已迁到 {@link CourseQueryService#checkName(String, Long)}；
     *             这里只为尚未迁移的内部调用保留，新代码不要再依赖。
     * @return 名称exist
     */
    @Deprecated
    NameExistVO checkName(String name, Long id);

    /**
     * 从指定课程中筛出符合状态条件的记录。
     *
     * @param idList 待检查是否存在的课程 ID 列表
     * @param statusList 允许匹配的课程状态编码
     * @return 存在且状态匹配的课程 ID 列表，无匹配项时返回 {@code null}
     */
    List<Long> queryExists(List<Long> idList,List<Integer> statusList);

    /**
     * 根据课程name模糊查询课程id列表
     * @param name 用于模糊查找课程名称的文本
     * @return 名称符合条件的课程 ID 列表
     */
    List<Long> queryCourseIdByName(String name);

    /**
     * 查询课程及其教学目录。
     *
     * @param courseId 课程ID
     * @return 课程与小节
     */
    CourseAndSectionVO queryCourseAndCatalogById(Long courseId);
}
