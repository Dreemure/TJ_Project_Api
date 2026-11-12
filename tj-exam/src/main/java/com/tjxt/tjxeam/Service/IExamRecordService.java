package com.tjxt.tjxeam.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjxeam.Entity.ExamRecord;
import com.tjxt.tjxeam.Model.Dto.ExamFormDTO;
import com.tjxt.tjxeam.Model.Dto.ExamSubmitDTO;
import com.tjxt.tjxeam.Model.Query.ExamRecordPageQuery;
import com.tjxt.tjxeam.Model.Vo.ExamRecordDetailVO;
import com.tjxt.tjxeam.Model.Vo.ExamRecordVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Model.Vo.ExamVO;

/**
 * <p>
 * 考试/练习记录 服务类
 * </p>
 */
public interface IExamRecordService extends IService<ExamRecord> {

    /**
     * 开始练习/考试：按小节取题，并返回本次作答的记录id。
     *
     * @param form 取题表单（sectionId 必传，type/courseId 可选）
     * @return 本次作答的记录id与题目列表；小节没有可答题目时 examId 为 null、questions 为空
     */
    ExamVO getExam(ExamFormDTO form);

    /**
     * 提交作答：逐题判分、落明细、回填成绩。
     *
     * @param submitDTO 提交表单（id 为取题返回的 examId）
     * @return 本次得分与是否通过
     */
    ExamResultVO submitExam(ExamSubmitDTO submitDTO);

    /**
     * 分页查询当前登录用户已交卷的考试记录。
     *
     * @param query 分页参数（pageNo / pageSize）
     * @return 按交卷时间倒序的分页结果
     */
    PageDTO<ExamRecordVO> queryMyExamPage(ExamRecordPageQuery query);

    /**
     * 查询考试记录批阅详情（只能查自己的记录）。
     *
     * @param id 考试记录id
     * @return 记录头部信息 + 逐题批阅结果
     */
    ExamRecordDetailVO queryExamRecordDetail(Long id);
}
