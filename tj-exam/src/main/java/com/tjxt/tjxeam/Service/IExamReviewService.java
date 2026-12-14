package com.tjxt.tjxeam.Service;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjxeam.Model.Dto.ExamReviewSubmitDTO;
import com.tjxt.tjxeam.Model.Query.ExamReviewPageQuery;
import com.tjxt.tjxeam.Model.Vo.ExamAiSuggestionVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Model.Vo.ExamReviewDetailVO;
import com.tjxt.tjxeam.Model.Vo.ExamReviewRecordVO;

import java.util.List;

/**
 * 教师端主观题人工批阅服务。
 */
public interface IExamReviewService {

    /**
     * 分页查询需人工批阅的考试记录（待批阅 / 已批阅）。
     *
     * @param query 分页与筛选条件（课程id、小节id、批阅状态）
     * @return 批阅记录分页结果
     */
    PageDTO<ExamReviewRecordVO> queryReviewPage(ExamReviewPageQuery query);

    /**
     * 查询单份试卷的批阅详情（含学员信息、每题快照、用户作答、参考答案、满分及已有评语）。
     *
     * @param recordId 考试记录id
     * @return 批阅详情
     */
    ExamReviewDetailVO queryReviewDetail(Long recordId);

    /**
     * 一次性提交整份试卷所有主观题的打分与评语，重算最终总分与是否通过，并通知学员。
     *
     * @param recordId  考试记录id
     * @param submitDTO 本次所有主观题的打分与评语
     * @return 批阅后的最终考试成绩
     */
    ExamResultVO submitReview(Long recordId, ExamReviewSubmitDTO submitDTO);

    /**
     * 调用 AIGC 为当前待批阅试卷的主观题生成建议得分与参考评语。
     * <p>只返回参考建议，不落库、不修改考试状态；老师确认调整后再调用 {@link #submitReview} 提交。</p>
     *
     * @param recordId 考试记录id
     * @return 按试卷顺序返回每道主观题的 AI 建议
     */
    List<ExamAiSuggestionVO> suggestSubjectiveGrades(Long recordId);
}
