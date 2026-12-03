package com.tjxt.tjlearning.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;
import com.tjxt.tjlearning.Model.Dto.LearningPlanDTO;
import com.tjxt.tjlearning.Model.Vo.LearningLessonVO;
import com.tjxt.tjlearning.Model.Vo.LearningPlanPageVO;
import com.tjxt.tjlearning.Service.ILearningLessonService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 学生课程表 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/lessons")
@Tag(name = "我的课表相关接口")
@RequiredArgsConstructor
public class LearningLessonController {

    private final ILearningLessonService lessonService;

    /**
     * 查询当前用户课表。
     *
     * @param query 分页和筛选条件
     * @return 学习课表的分页结果
     */
    @GetMapping("/page")
    @Operation(description = "分页查询我的课表")
    public PageDTO<LearningLessonVO> queryMyLessons(PageQuery query) {
        return lessonService.queryMyLessons(query);
    }

    /**
     * 查询当前用户当前课表。
     *
     * @return 学习课表
     */
    @GetMapping("/now")
    @Operation(description = "查询我正在学习的课程")
    public LearningLessonVO queryMyCurrentLesson() {
        return lessonService.queryMyCurrentLesson();
    }

    /**
     * 按课程ID查询课表。
     *
     * @param courseId 课程id
     * @return 学习课表
     */
    @GetMapping("/{courseId}")
    @Operation(description = "查询指定课程信息")
    public LearningLessonVO queryLessonByCourseId(
            @Parameter(description = "课程id" ,example = "1") @PathVariable("courseId") Long courseId) {
        return lessonService.queryLessonByCourseId(courseId);
    }

    /**
     * 从学习课表移除指定课程。
     *
     * @param courseId 课程id
     */
    @DeleteMapping("/{courseId}")
    @Operation(description = "删除指定课程信息")
    public void deleteCourseFromLesson(
            @Parameter(description = "课程id" ,example = "1") @PathVariable("courseId") Long courseId) {
        lessonService.deleteCourseFromLesson(null, courseId);
    }

    /**
     * 按课程统计学习课表。
     *
     * @param courseId 课程id
     * @return 学习课表的统计值
     */
    @Operation(description = "统计课程学习人数")
    @GetMapping("/{courseId}/count")
    public Integer countLearningLessonByCourse(
            @Parameter(description = "课程id" ,example = "1") @PathVariable("courseId") Long courseId){
        return lessonService.countLearningLessonByCourse(courseId);
    }

    /**
     * 判断是否课表有效。
     *
     * @param courseId 课程id
     * @return 该计算或查询得到的数值
     */
    @Operation(description = "校验当前课程是否已经报名")
    @GetMapping("/{courseId}/valid")
    public Long isLessonValid(
            @Parameter(description = "课程id" ,example = "1") @PathVariable("courseId") Long courseId){
        return lessonService.isLessonValid(courseId);
    }

    /**
     * 创建学习计划。
     *
     * @param planDTO 调用方传入的学习计划数据
     */
    @Operation(description = "创建学习计划")
    @PostMapping("/plans")
    public void createLearningPlans(@Valid @RequestBody LearningPlanDTO planDTO){
        lessonService.createLearningPlan(planDTO.getCourseId(), planDTO.getFreq());
    }

    /**
     * 查询当前用户计划。
     *
     * @param query 分页和筛选条件
     * @return 学习计划分页
     */
    @Operation(description = "查询我的学习计划")
    @GetMapping("/plans")
    public LearningPlanPageVO queryMyPlans(PageQuery query){
        return lessonService.queryMyPlans(query);
    }
}
