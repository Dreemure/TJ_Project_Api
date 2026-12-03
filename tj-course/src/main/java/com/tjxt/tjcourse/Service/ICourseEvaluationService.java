package com.tjxt.tjcourse.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjcourse.Entity.CourseEvaluation;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationFormDTO;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationPageQuery;
import com.tjxt.tjcourse.Model.Dto.CourseEvaluationReplyFormDTO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationReplyVO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationSummaryVO;
import com.tjxt.tjcourse.Model.Vo.CourseEvaluationVO;

/**
 * 课程评价服务。
 *
 */
public interface ICourseEvaluationService extends IService<CourseEvaluation> {

    /**
     * 提交（或覆盖）当前登录用户对某门课的评价。
     *
     * <p>语义是 <b>upsert</b>：一个用户对一门课只有一条评价（表上有唯一键
     * {@code uk_user_course}）。已评价过再提交就是"改评价"，而不是新增一条 ——
     * 前端按钮写的是"评价课程"，用户点第二次的心理预期是"改一下上次的评价"。</p>
     *
     * <p>评价人从 {@code UserContext} 取，不接受入参传入。</p>
     *
     * @param form 评价表单（课程id / 评分 / 内容 / 是否匿名）
     */
    void saveEvaluation(CourseEvaluationFormDTO form);

    /**
     * 分页查询某门课的评价（公开接口，不需要登录）。
     *
     * <p>匿名评价的 {@code userName} / {@code userIcon} / {@code userId} 都会被抹掉，
     * 见 {@link CourseEvaluationVO} 的类注释。</p>
     *
     * @param query 查询条件（课程id 必传）
     * @return 分页结果
     */
    PageDTO<CourseEvaluationVO> queryEvaluationPage(CourseEvaluationPageQuery query);

    /**
     * 汇总某门课的评价：平均分、总数、好评率。
     *
     * <p>由数据库聚合，不把明细拉回内存（见 {@link CourseEvaluationSummaryVO} 的类注释）。</p>
     *
     * @param courseId 课程id
     * @return 汇总结果；没有评价时各项为 0
     */
    CourseEvaluationSummaryVO queryEvaluationSummary(Long courseId);

    /**
     * 查询<b>当前登录用户</b>对某门课的评价。
     *
     * <p>给前端判断按钮状态用：已评价过就把按钮文案改成"修改评价"，
     * 并把上次的评分/内容回填到表单里。没评价过或未登录返回 {@code null}。</p>
     *
     * @param courseId 课程id
     * @return 我的评价（不抹匿名信息 —— 那是自己的数据）；没有则 null
     */
    CourseEvaluationVO queryMyEvaluation(Long courseId);

    /**
     * 分页读取课程评价的回复。
     *
     * @param evaluationId 评价 ID
     * @param query 分页和筛选条件
     * @return 课程评价回复的分页结果
     */
    PageDTO<CourseEvaluationReplyVO> queryReplies(Long evaluationId, PageQuery query);

    /**
     * 保存对课程评价的回复。
     *
     * @param evaluationId 评价 ID
     * @param form 提交的课程评价回复表单信息
     */
    void saveReply(Long evaluationId, CourseEvaluationReplyFormDTO form);
}
