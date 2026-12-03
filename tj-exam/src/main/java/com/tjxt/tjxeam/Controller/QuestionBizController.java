package com.tjxt.tjxeam.Controller;

import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionBizDTO;
import com.tjxt.tjxeam.Service.IQuestionBizService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * <p>
 * 问题和业务关联表，例如把小节id和问题id关联，一个小节下可以有多个问题 前端控制器
 * </p>
 */
@Tag(name = "题目管理相关接口")
@RestController
@RequestMapping("/v2/question-biz")
@RequiredArgsConstructor
public class QuestionBizController {

    private final IQuestionBizService bizService;

    /**
     * 批量保存题目和业务关系。
     *
     * @param qbs 业务对象与题目的关联列表
     */
    @Operation(summary = "批量保存题目和业务关系")
    @PostMapping("list")
    public void saveQuestionBizInfoBatch(@RequestBody List<QuestionBizDTO> qbs){
        bizService.saveQuestionBizInfoBatch(qbs);
    }

    /**
     * 查询与业务有关的题目id。
     *
     * @param bizId 业务id
     * @return 问题业务列表
     */
    @Operation(summary = "查询与业务有关的题目id")
    @GetMapping("/biz/{id}")
    public List<QuestionBizDTO> queryQuestionIdsByBizId(@Parameter(name = "id",description = "业务id") @PathVariable("id") Long bizId){
        return bizService.queryQuestionIdsByBizId(bizId);
    }

    /**
     * 批量查询与业务有关的题目id。
     *
     * @param bizIds 业务id集合
     * @return 问题业务列表
     */
    @Operation(summary = "批量查询与业务有关的题目id")
    @GetMapping("/biz/list")
    public List<QuestionBizDTO> queryQuestionIdsByBizIds(@Parameter(name = "ids", description = "业务id集合") @RequestParam("ids") List<Long> bizIds){
        return bizService.queryQuestionIdsByBizIds(bizIds);
    }

    /**
     * 查询业务下的题目分数和。
     *
     * @param bizIds 业务 ID 集合
     * @return 本次操作汇总得到的键值结果
     */
    @Operation(summary = "查询业务下的题目分数和")
    @GetMapping("/scores")
    public Map<Long, Integer> queryQuestionScoresByBizIds(@RequestParam("ids") List<Long> bizIds){
        return bizService.queryQuestionScoresByBizIds(bizIds);
    }
}

