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

    void addUserLessons(Long userId, List<Long> courseIds);

    /** 处理带事件唯一键的支付消息，重复事件直接忽略。 */
    void addUserLessons(Long userId, List<Long> courseIds, String eventId);

    PageDTO<LearningLessonVO> queryMyLessons(PageQuery query);

    LearningLessonVO queryMyCurrentLesson();

    LearningLessonVO queryLessonByCourseId(Long courseId);

    void deleteCourseFromLesson(Long userId, Long courseId);

    /** 处理带事件唯一键的退款消息，重复事件直接忽略。 */
    void deleteCourseFromLesson(Long userId, Long courseId, String eventId);

    Integer countLearningLessonByCourse(Long courseId);

    Long isLessonValid(Long courseId);

    LearningLesson queryByUserAndCourseId(Long userId, Long courseId);

    void createLearningPlan(Long courseId, Integer freq);

    LearningPlanPageVO queryMyPlans(PageQuery query);
}

