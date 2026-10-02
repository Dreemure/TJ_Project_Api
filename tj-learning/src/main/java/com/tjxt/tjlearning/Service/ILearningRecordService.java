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

    LearningLessonDTO queryLearningRecordByCourse(Long courseId);

    void addLearningRecord(LearningRecordFormDTO formDTO);
}
