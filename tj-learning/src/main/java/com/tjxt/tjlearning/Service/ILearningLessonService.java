package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjlearning.Entity.LearningLesson;
import com.tjxt.tjlearning.Model.Vo.LearningLessonVO;
import com.tjxt.tjlearning.Model.Vo.LearningPlanPageVO;

import java.util.List;

/**
 * <p>
 * 学生课程表 服务类
 * </p>
 */
public interface ILearningLessonService extends IService<LearningLesson> {

    /**
     * 将指定课程加入用户的学习课表。
     *
     * @param userId 用户 ID
     * @param courseIds 课程 ID集合
     */
    void addUserLessons(Long userId, List<Long> courseIds);

    /**
     * 处理带事件唯一键的支付消息，重复事件直接忽略。
     *
     * @param userId 用户 ID
     * @param courseIds 课程 ID集合
     * @param eventId 事件标识，用于识别同一事件
     */
    void addUserLessons(Long userId, List<Long> courseIds, String eventId);

    /**
     * 分页读取当前用户的学习课表。
     *
     * @param query 分页和筛选条件
     * @return 学习课表的分页结果
     */
    PageDTO<LearningLessonVO> queryMyLessons(PageQuery query);

    /**
     * 读取当前用户最近学习的课表记录。
     *
     * @return 学习课表
     */
    LearningLessonVO queryMyCurrentLesson();

    /**
     * 按课程 ID查询课表。
     *
     * @param courseId 课程 ID
     * @return 学习课表
     */
    LearningLessonVO queryLessonByCourseId(Long courseId);

    /**
     * 从学习课表移除指定课程。
     *
     * @param userId 用户 ID
     * @param courseId 课程 ID
     */
    void deleteCourseFromLesson(Long userId, Long courseId);

    /**
     * 处理带事件唯一键的退款消息，重复事件直接忽略。
     *
     * @param userId 用户 ID
     * @param courseId 课程 ID
     * @param eventId 事件标识，用于识别同一事件
     */
    void deleteCourseFromLesson(Long userId, Long courseId, String eventId);

    /**
     * 按课程统计学习课表。
     *
     * @param courseId 课程 ID
     * @return 学习课表的统计值
     */
    Integer countLearningLessonByCourse(Long courseId);

    /**
     * 检查课表中的指定课程是否仍然有效。
     *
     * @param courseId 课程 ID
     * @return 该计算或查询得到的数值
     */
    Long isLessonValid(Long courseId);

    /**
     * 按用户和课程 ID 查询课表项。
     *
     * @param userId 用户 ID
     * @param courseId 课程 ID
     * @return 学习课表
     */
    LearningLesson queryByUserAndCourseId(Long userId, Long courseId);

    /**
     * 创建学习计划。
     *
     * @param courseId 课程 ID
     * @param freq 学习计划每周安排的学习次数
     */
    void createLearningPlan(Long courseId, Integer freq);

    /**
     * 读取当前用户的学习计划。
     *
     * @param query 分页和筛选条件
     * @return 学习计划分页
     */
    LearningPlanPageVO queryMyPlans(PageQuery query);
}

