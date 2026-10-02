package com.tjxt.tjxeam.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionDTO;
import com.tjxt.tjxeam.Model.Dto.QuestionFormDTO;
import com.tjxt.tjxeam.Model.Query.QuestionPageQuery;
import com.tjxt.tjxeam.Model.Vo.QuestionDetailVO;
import com.tjxt.tjxeam.Model.Vo.QuestionPageVO;
import com.tjxt.tjxeam.Service.IQuestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Tag(name = "题目管理相关接口")
@RestController
@RequestMapping("/v2/questions")
@RequiredArgsConstructor
public class QuestionController {

    private final IQuestionService questionService;

    @Operation(summary = "新增题目")
    @PostMapping
    public void addQuestion(@Valid @RequestBody QuestionFormDTO questionDTO) {
        questionService.addQuestion(questionDTO);
    }

    @Operation(summary = "修改题目")
    @PutMapping("/{id}")
    public void updateQuestion(
            @Parameter(name = "id", description = "要修改的题目的id") @PathVariable("id") Long id,
            @RequestBody QuestionFormDTO questionDTO) {
        questionDTO.setId(id);
        questionService.updateQuestion(questionDTO);
    }

    @Operation(summary = "删除题目")
    @DeleteMapping("/{id}")
    public void deleteQuestionById(
            @Parameter(name = "id", description = "要删除的题目的id") @PathVariable("id") Long id) {
        questionService.deleteQuestionById(id);
    }

    @Operation(summary = "分页查询题目")
    @GetMapping("/page")
    public PageDTO<QuestionPageVO> queryQuestionByPage(QuestionPageQuery query) {
        return questionService.queryQuestionByPage(query);
    }

    @Operation(summary = "查询题目详情")
    @GetMapping("/{id}")
    public QuestionDetailVO queryQuestionDetailById(
            @Parameter(name = "id", description = "要查询的题目的id") @PathVariable("id") Long id) {
        return questionService.queryQuestionDetailById(id);
    }

    @Operation(summary = "查询题目列表")
    @GetMapping("/list")
    public List<QuestionDTO> queryQuestionByIds(
            @Parameter(name = "ids", description = "要查询的题目的id集合") @RequestParam("ids") List<Long> ids) {
        return questionService.queryQuestionByIds(ids);
    }

    @Operation(summary = "查询题目分值")
    @GetMapping("/scores")
    public Map<Long, Integer> queryQuestionScores(
            @Parameter(name = "ids", description = "要查询的题目的id集合") @RequestParam("ids") List<Long> ids) {
        return questionService.queryQuestionScores(ids);
    }

    @Operation(summary = "查询老师出题数量")
    @GetMapping("/numOfTeacher")
    public Map<Long, Integer> countSubjectNumOfTeacher(
            @Parameter(name = "ids", description = "要查询的老师的集合") @RequestParam("ids") List<Long> createrIds) {
        return questionService.countQuestionNumOfCreater(createrIds);
    }

    @Operation(summary = "查询业务关联的题目列表")
    @GetMapping("/listOfBiz")
    public List<QuestionDTO> queryQuestionByBizId(
            @Parameter(name = "bizId", description = "要查询的题目的业务id") @RequestParam("bizId") Long bizId) {
        return questionService.queryQuestionByBizId(bizId);
    }

    @Operation(summary = "校验名称是否有效，存在则无效返回false，不存在返回true")
    @GetMapping("/checkName")
    public Boolean checkNameValid(
            @Parameter(name = "name", description = "题目名称") @RequestParam("name") String name) {
        return questionService.checkNameValid(name);
    }
}