package com.tjxt.tjxeam.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjxeam.Entity.ExamRecordDetail;
import com.tjxt.tjxeam.Mapper.ExamRecordDetailMapper;
import com.tjxt.tjxeam.Service.IExamRecordDetailService;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 考试作答明细 服务实现类
 * </p>
 */
@Service
public class ExamRecordDetailServiceImpl
        extends ServiceImpl<ExamRecordDetailMapper, ExamRecordDetail>
        implements IExamRecordDetailService {

}
