package com.tjxt.tjxeam.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjxeam.Entity.ExamRecordDetail;

/**
 * <p>
 * 考试作答明细 服务类
 * </p>
 *
 * <p>明细只在交卷时由 {@code ExamRecordServiceImpl} 批量写入、在批阅详情里整表读出，
 * 没有独立的业务规则，所以接口保持空实现（与 IQuestionDetailService 同一写法）。</p>
 */
public interface IExamRecordDetailService extends IService<ExamRecordDetail> {

}
