package com.tjxt.tjxeam.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjxeam.Model.Dto.ExamFormDTO;
import com.tjxt.tjxeam.Model.Dto.ExamSubmitDTO;
import com.tjxt.tjxeam.Model.Query.ExamRecordPageQuery;
import com.tjxt.tjxeam.Model.Vo.ExamRecordDetailVO;
import com.tjxt.tjxeam.Model.Vo.ExamRecordVO;
import com.tjxt.tjxeam.Model.Vo.ExamResultVO;
import com.tjxt.tjxeam.Model.Vo.ExamVO;
import com.tjxt.tjxeam.Service.IExamRecordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 练习与考试接口，经网关路径 /exam/v2/exams 访问。
 * <p>用户身份从上下文读取，不能由请求参数指定；响应由公共组件统一包装。
 */
@Tag(name = "练习与考试相关接口", description = "取题作答、交卷判分、我的考试记录与批阅详情")
@RestController
@RequestMapping("/v2/exams")
@RequiredArgsConstructor
public class ExamController {

    private final IExamRecordService examRecordService;

    /**
     * 开始练习/考试：按小节取题。
     *
     * <p>返回的 {@code examId} 是本次作答的记录id（未交卷记录会复用），交卷时原样回传；
     * 小节没有可答题目时 {@code examId} 为 null、{@code questions} 为空数组。</p>
     *
     * <p>题目里<b>不含正确答案与解析</b>：作答阶段回传等于泄题。</p>
     *
     * @param form 取题表单：sectionId（必传）、type（1练习 2考试，默认练习）、courseId（可选）
     * @return 题库
     */
    @Operation(summary = "开始练习/考试，取本次作答的题目")
    @PostMapping
    public ExamVO getExam(@Valid @RequestBody ExamFormDTO form) {
        return examRecordService.getExam(form);
    }

    /**
     * 提交答案：逐题判分并回填成绩。
     *
     * <p>判分规则、passed 阈值、主观题处理见 {@code ExamRecordServiceImpl} 的类注释。</p>
     *
     * @param submitDTO 提交表单：id 为取题返回的 examId，examDetails 为各题作答
     * @return 题库结果
     */
    @Operation(summary = "提交答案并判分")
    @PostMapping("/details")
    public ExamResultVO submitExam(@Valid @RequestBody ExamSubmitDTO submitDTO) {
        return examRecordService.submitExam(submitDTO);
    }

    /**
     * 分页查询我的考试记录（只含已交卷的记录）。
     *
     * @param query 分页参数 pageNo / pageSize
     * @return 题库记录的分页结果
     */
    @Operation(summary = "分页查询我的考试记录")
    @GetMapping("/page")
    public PageDTO<ExamRecordVO> queryMyExamPage(ExamRecordPageQuery query) {
        return examRecordService.queryMyExamPage(query);
    }

    /**
     * 查询考试记录批阅详情（含每题的用户答案、正确答案、解析与得分）。
     *
     * @param id 考试记录id
     * @return 题库记录明细
     */
    @Operation(summary = "查询考试记录批阅详情")
    @GetMapping("/details")
    public ExamRecordDetailVO queryExamRecordDetail(
            @Parameter(name = "id", description = "考试记录id") @RequestParam("id") Long id) {
        return examRecordService.queryExamRecordDetail(id);
    }
}
