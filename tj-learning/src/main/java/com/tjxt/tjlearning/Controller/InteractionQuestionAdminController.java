package com.tjxt.tjlearning.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Model.Query.QuestionAdminPageQuery;
import com.tjxt.tjlearning.Model.Vo.QuestionAdminVO;
import com.tjxt.tjlearning.Service.IInteractionQuestionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 互动提问的问题表 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/admin/questions")
@Tag(name = "互动问答相关接口")
@RequiredArgsConstructor
public class InteractionQuestionAdminController {

    private final IInteractionQuestionService questionService;

    /**
     * 分页查询问题管理端。
     *
     * @param query 分页和筛选条件
     * @return 问题管理端的分页结果
     */
    @Operation(description = "管理端分页查询互动问题")
    @GetMapping("page")
    public PageDTO<QuestionAdminVO> queryQuestionPageAdmin(QuestionAdminPageQuery query){
        return questionService.queryQuestionPageAdmin(query);
    }

    /**
     * 按ID管理端查询问题。
     *
     * @param id 互动问题管理端 ID
     * @return 问题管理端
     */
    @Operation(description = "管理端根据id查询互动问题")
    @GetMapping("{id}")
    public QuestionAdminVO queryQuestionByIdAdmin(@PathVariable("id") Long id){
        return questionService.queryQuestionByIdAdmin(id);
    }

    /**
     * 处理隐藏问题。
     *
     * @param id 问题id
     * @param hidden 是否隐藏，true/false
     */
    @PreAuthorize("hasAuthority('learning:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(description = "隐藏或显示问题")
    @PutMapping("/{id}/hidden/{hidden}")
    public void hiddenQuestion(
            @Parameter(description = "问题id", example = "1") @PathVariable("id") Long id,
            @Parameter(description = "是否隐藏，true/false", example = "true") @PathVariable("hidden") Boolean hidden
    ){
        questionService.hiddenQuestion(id, hidden);
    }
}

