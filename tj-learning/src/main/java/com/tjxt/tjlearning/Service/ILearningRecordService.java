package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjlearning.Entity.LearningRecord;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningLessonDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningRecordFormDTO;

/**
 * <p>
 * 学习记录表 服务类
 * </p>
 */
public interface ILearningRecordService extends IService<LearningRecord> {

    /**
     * 按课程查询学习记录。
     *
     * @param courseId 课程ID
     * @return 学习课表
     */
    LearningLessonDTO queryLearningRecordByCourse(Long courseId);

    /**
     * 新增学习记录。
     *
     * @param formDTO 调用方传入的学习记录表单数据
     */
    void addLearningRecord(LearningRecordFormDTO formDTO);
}
