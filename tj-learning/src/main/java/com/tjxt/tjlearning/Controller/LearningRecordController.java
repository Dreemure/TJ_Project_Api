package com.tjxt.tjlearning.Controller;

import com.tjxt.tjlearning.Service.ILearningRecordService;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningLessonDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningRecordFormDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 学习记录表 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/learning-records")
@Tag(name = "学习记录的相关接口")
@RequiredArgsConstructor
public class LearningRecordController {

    private final ILearningRecordService recordService;

    /**
     * 按课程查询学习记录。
     *
     * @param courseId 课程id
     * @return 学习课表
     */
    @Operation(description = "查询指定课程的学习记录")
    @GetMapping("/course/{courseId}")
    public LearningLessonDTO queryLearningRecordByCourse(
            @Parameter(description = "课程id", example = "2") @PathVariable("courseId") Long courseId){
        return recordService.queryLearningRecordByCourse(courseId);
    }

    /**
     * 新增学习记录。
     *
     * @param formDTO 调用方传入的学习记录表单数据
     */
    @Operation(description = "提交学习记录")
    @PostMapping
    public void addLearningRecord(@RequestBody LearningRecordFormDTO formDTO){
        recordService.addLearningRecord(formDTO);
    }
}

