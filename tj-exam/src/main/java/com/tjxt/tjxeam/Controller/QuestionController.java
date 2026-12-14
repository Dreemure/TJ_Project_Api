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
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 提供题库题目相关的 HTTP 接口。
 */
@Tag(name = "题目管理相关接口")
@RestController
@RequestMapping("/v2/questions")
@RequiredArgsConstructor
public class QuestionController {

    private final IQuestionService questionService;

    /**
     * 新增题目。
     *
     * @param questionDTO 调用方传入的问题表单数据
     */
    @PreAuthorize("hasAuthority('exam:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "新增题目")
    @PostMapping
    public void addQuestion(@Valid @RequestBody QuestionFormDTO questionDTO) {
        questionService.addQuestion(questionDTO);
    }

    /**
     * 修改题目。
     *
     * @param id 要修改的题目的id
     * @param questionDTO 调用方传入的问题表单数据
     */
    @PreAuthorize("hasAuthority('exam:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "修改题目")
    @PutMapping("/{id}")
    public void updateQuestion(
            @Parameter(name = "id", description = "要修改的题目的id") @PathVariable("id") Long id,
            @RequestBody QuestionFormDTO questionDTO) {
        questionDTO.setId(id);
        questionService.updateQuestion(questionDTO);
    }

    /**
     * 删除题目。
     *
     * @param id 要删除的题目的id
     */
    @PreAuthorize("hasAuthority('exam:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(summary = "删除题目")
    @DeleteMapping("/{id}")
    public void deleteQuestionById(
            @Parameter(name = "id", description = "要删除的题目的id") @PathVariable("id") Long id) {
        questionService.deleteQuestionById(id);
    }

    /**
     * 分页查询题目。
     *
     * @param query 分页和筛选条件
     * @return 问题分页的分页结果
     */
    @Operation(summary = "分页查询题目")
    @GetMapping("/page")
    public PageDTO<QuestionPageVO> queryQuestionByPage(QuestionPageQuery query) {
        return questionService.queryQuestionByPage(query);
    }

    /**
     * 查询题目详情。
     *
     * @param id 要查询的题目的id
     * @return 问题明细
     */
    @Operation(summary = "查询题目详情")
    @GetMapping("/{id}")
    public QuestionDetailVO queryQuestionDetailById(
            @Parameter(name = "id", description = "要查询的题目的id") @PathVariable("id") Long id) {
        return questionService.queryQuestionDetailById(id);
    }

    /**
     * 查询题目列表。
     *
     * @param ids 要查询的题目的id集合
     * @return 问题列表
     */
    @Operation(summary = "查询题目列表")
    @GetMapping("/list")
    public List<QuestionDTO> queryQuestionByIds(
            @Parameter(name = "ids", description = "要查询的题目的id集合") @RequestParam("ids") List<Long> ids) {
        return questionService.queryQuestionByIds(ids);
    }

    /**
     * 查询题目分值。
     *
     * @param ids 要查询的题目的id集合
     * @return 本次操作汇总得到的键值结果
     */
    @Operation(summary = "查询题目分值")
    @GetMapping("/scores")
    public Map<Long, Integer> queryQuestionScores(
            @Parameter(name = "ids", description = "要查询的题目的id集合") @RequestParam("ids") List<Long> ids) {
        return questionService.queryQuestionScores(ids);
    }

    /**
     * 查询老师出题数量。
     *
     * @param createrIds 要查询的老师的集合
     * @return 本次操作汇总得到的键值结果
     */
    @Operation(summary = "查询老师出题数量")
    @GetMapping("/numOfTeacher")
    public Map<Long, Integer> countSubjectNumOfTeacher(
            @Parameter(name = "ids", description = "要查询的老师的集合") @RequestParam("ids") List<Long> createrIds) {
        return questionService.countQuestionNumOfCreater(createrIds);
    }

    /**
     * 查询业务关联的题目列表。
     *
     * @param bizId 要查询的题目的业务id
     * @return 问题列表
     */
    @Operation(summary = "查询业务关联的题目列表")
    @GetMapping("/listOfBiz")
    public List<QuestionDTO> queryQuestionByBizId(
            @Parameter(name = "bizId", description = "要查询的题目的业务id") @RequestParam("bizId") Long bizId) {
        return questionService.queryQuestionByBizId(bizId);
    }

    /**
     * 校验名称是否有效，存在则无效返回false，不存在返回true。
     *
     * @param name 题目名称
     * @param id   可选，编辑场景排除当前题目自身
     * @return 满足该校验条件时为 {@code true}
     */
    @Operation(summary = "校验名称是否有效，存在则无效返回false，不存在返回true")
    @GetMapping("/checkName")
    public Boolean checkNameValid(
            @Parameter(name = "name", description = "题目名称") @RequestParam("name") String name,
            @Parameter(name = "id", description = "可选，编辑时排除的题目id") @RequestParam(value = "id", required = false) Long id) {
        return questionService.checkNameValid(name, id);
    }
}