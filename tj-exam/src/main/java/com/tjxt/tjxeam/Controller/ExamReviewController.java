package com.tjxt.tjxeam.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjxeam.Model.Dto.ExamReviewSubmitDTO;
import com.tjxt.tjxeam.Model.Query.ExamReviewPageQuery;
import com.tjxt.tjxeam.Model.Vo.ExamAiSuggestionVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Model.Vo.ExamReviewDetailVO;
import com.tjxt.tjxeam.Model.Vo.ExamReviewRecordVO;
import com.tjxt.tjxeam.Service.IExamReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 教师端主观题人工批阅接口，经网关路径 /exam/v2/exams/reviews 访问。
 * <p>统一由 {@code exam:review} 权限码控制（超级管理员、教师、课程管理员）；
 * 批阅人身份从上下文读取，不接收前端传入。</p>
 */
@Tag(name = "主观题人工批阅接口", description = "教师端待批阅列表、批阅详情、提交批阅与 AI 建议分")
@RestController
@RequestMapping("/v2/exams/reviews")
@RequiredArgsConstructor
public class ExamReviewController {

    private final IExamReviewService examReviewService;

    /**
     * 分页查询主观题批阅队列（可按课程、小节、状态筛选）。
     *
     * @param query 分页与筛选参数
     * @return 批阅记录分页结果
     */
    @Operation(summary = "分页查询主观题批阅列表")
    @GetMapping("/page")
    @PreAuthorize("hasAuthority('exam:review')")
    public PageDTO<ExamReviewRecordVO> queryReviewPage(@Valid ExamReviewPageQuery query) {
        return examReviewService.queryReviewPage(query);
    }

    /**
     * 查询单份试卷的批阅详情（含学员信息、主观题作答、参考答案、解析与满分）。
     *
     * @param recordId 考试记录id
     * @return 批阅详情
     */
    @Operation(summary = "查询试卷批阅详情")
    @GetMapping("/{recordId}")
    @PreAuthorize("hasAuthority('exam:review')")
    public ExamReviewDetailVO queryReviewDetail(
            @Parameter(description = "考试记录id", required = true) @PathVariable("recordId") Long recordId) {
        return examReviewService.queryReviewDetail(recordId);
    }

    /**
     * 提交整份试卷的主观题批阅结果（一次性提交所有主观题得分与评语）。
     *
     * @param recordId 考试记录id
     * @param dto      各主观题的得分与评语
     * @return 重算后的最终考试成绩
     */
    @Operation(summary = "提交主观题批阅结果")
    @PutMapping("/{recordId}")
    @PreAuthorize("hasAuthority('exam:review')")
    public ExamResultVO submitReview(
            @Parameter(description = "考试记录id", required = true) @PathVariable("recordId") Long recordId,
            @Valid @RequestBody ExamReviewSubmitDTO dto) {
        return examReviewService.submitReview(recordId, dto);
    }

    /**
     * 调用 AIGC 为待批阅试卷的主观题生成建议得分与参考评语（仅作参考，不落库）。
     *
     * @param recordId 考试记录id
     * @return 每道主观题的 AI 建议分与参考评语
     */
    @Operation(summary = "生成主观题 AI 建议分与评语")
    @PostMapping("/{recordId}/ai-suggest")
    @PreAuthorize("hasAuthority('exam:review')")
    public List<ExamAiSuggestionVO> suggestSubjectiveGrades(
            @Parameter(description = "考试记录id", required = true) @PathVariable("recordId") Long recordId) {
        return examReviewService.suggestSubjectiveGrades(recordId);
    }
}
