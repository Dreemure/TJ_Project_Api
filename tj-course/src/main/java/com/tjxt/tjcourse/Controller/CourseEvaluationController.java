package com.tjxt.tjcourse.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationFormDTO;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationPageQuery;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationReplyFormDTO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationReplyVO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationSummaryVO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationVO;
import com.tjxt.tjcourse.Service.ICourseEvaluationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

/**
 * 课程评价接口。
 *
 * <p>网关路由：{@code /course/v2/evaluations/**} → course-service 收 {@code /v2/evaluations/**}
 * （与其它课程接口一致，前缀由网关 {@code StripPrefix} 去掉）。</p>
 *
 * <p><b>查询是公开的、提交要登录</b>：课程详情页对未登录用户也要能看到评价，
 * 所以两个查询接口不校验身份（网关白名单里没有它们，但网关只做认证拦截，
 * 业务侧的"谁在评价"由 {@code UserContext} 决定 —— 提交时取不到用户会直接 400）。</p>
 *
 */
@Tag(name = "课程评价接口", description = "课程评价相关接口")
@RestController
@RequestMapping("/v2/evaluations")
@Slf4j
@Validated
@RequiredArgsConstructor
public class CourseEvaluationController {

    private final ICourseEvaluationService evaluationService;

    /**
     * 提交或修改评价。
     *
     * <p>语义是 upsert：同一用户对同一课程只有一条评价，重复提交即"改评价"
     * （表上有唯一键 {@code uk_user_course} 兜底）。评价人从 {@code UserContext} 取。</p>
     * @param form 提交的课程评价表单信息
     */
    @Operation(summary = "提交或修改课程评价")
    @PostMapping
    public void saveEvaluation(@Valid @RequestBody CourseEvaluationFormDTO form) {
        evaluationService.saveEvaluation(form);
    }

    /**
     * 分页查询某门课的评价（公开；匿名评价不返回昵称与头像）
     *
     * @param query 分页和筛选条件
     * @return 课程评价的分页结果
     */
    @Operation(summary = "分页查询课程评价")
    @GetMapping("/page")
    public PageDTO<CourseEvaluationVO> queryEvaluationPage(@Valid CourseEvaluationPageQuery query) {
        return evaluationService.queryEvaluationPage(query);
    }

    /**
     * 汇总某门课的评价：平均分 / 总数 / 好评率（由数据库聚合，不受分页影响）
     *
     * @param courseId 课程id
     * @return 课程评价汇总
     */
    @Operation(summary = "查询课程评价汇总")
    @GetMapping("/summary")
    public CourseEvaluationSummaryVO queryEvaluationSummary(
            @Parameter(name = "courseId", description = "课程id", example = "1", in = ParameterIn.QUERY)
            @RequestParam("courseId") Long courseId) {
        return evaluationService.queryEvaluationSummary(courseId);
    }

    /**
     * 查询当前登录用户对某门课的评价。
     *
     * <p>给前端判断按钮状态用（"评价课程" 还是 "修改评价"，并回填上次的内容）。
     * 没登录或没评价过都返回 {@code null} —— 这是状态查询，不是错误。</p>
     * @param courseId 课程id
     * @return 课程评价
     */
    @Operation(summary = "查询我的课程评价")
    @GetMapping("/mine")
    public CourseEvaluationVO queryMyEvaluation(
            @Parameter(name = "courseId", description = "课程id", example = "1", in = ParameterIn.QUERY)
            @RequestParam("courseId") Long courseId) {
        return evaluationService.queryMyEvaluation(courseId);
    }

    /**
     * 分页查询评价下的回复。
     *
     * @param evaluationId 评价 ID
     * @param query 分页和筛选条件
     * @return 课程评价回复的分页结果
     */
    @Operation(summary = "分页查询评价下的回复")
    @GetMapping("/{evaluationId}/replies")
    public PageDTO<CourseEvaluationReplyVO> queryReplies(
            @PathVariable("evaluationId") Long evaluationId, @Valid PageQuery query) {
        return evaluationService.queryReplies(evaluationId, query);
    }

    /**
     * 回复评价或回复该评价下的另一条回复。
     *
     * @param evaluationId 评价 ID
     * @param form 提交的课程评价回复表单信息
     */
    @Operation(summary = "回复评价或回复该评价下的另一条回复")
    @PostMapping("/{evaluationId}/replies")
    public void saveReply(@PathVariable("evaluationId") Long evaluationId,
                          @Valid @RequestBody CourseEvaluationReplyFormDTO form) {
        evaluationService.saveReply(evaluationId, form);
    }
}
