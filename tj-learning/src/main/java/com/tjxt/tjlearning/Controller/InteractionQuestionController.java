package com.tjxt.tjlearning.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Model.Dto.QuestionFormDTO;
import com.tjxt.tjlearning.Model.Query.QuestionPageQuery;
import com.tjxt.tjlearning.Model.Vo.QuestionVO;
import com.tjxt.tjlearning.Service.IInteractionQuestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 互动提问的问题表 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/questions")
@Tag(name = "互动问答相关接口")
@RequiredArgsConstructor
public class InteractionQuestionController {

    private final IInteractionQuestionService questionService;

    @Operation(description = "新增互动问题")
    @PostMapping
    public void saveQuestion(@Valid @RequestBody QuestionFormDTO questionDTO){
        questionService.saveQuestion(questionDTO);
    }

    @Operation(description = "修改提问")
    @PutMapping("/{id}")
    public void updateQuestion(
            @Parameter(description = "要修改的问题的id") @PathVariable("id") Long id,
            @RequestBody QuestionFormDTO questionDTO){
        questionService.updateQuestion(id, questionDTO);
    }

    @Operation(description = "分页查询互动问题")
    @GetMapping("page")
    public PageDTO<QuestionVO> queryQuestionPage(QuestionPageQuery query){
        return questionService.queryQuestionPage(query);
    }

    @Operation(description = "根据id查询互动问题")
    @GetMapping("{id}")
    public QuestionVO queryQuestionById(@Parameter(description = "问题id", example = "1") @PathVariable("id") Long id){
        return questionService.queryQuestionById(id);
    }

    @Operation(description = "根据id删除当前用户问题")
    @DeleteMapping("/{id}")
    public void deleteQuestion(
            @Parameter(description = "问题id", example = "1") @PathVariable("id") Long id
    ){
        questionService.deleteById(id);
    }
}