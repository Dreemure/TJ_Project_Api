package com.tjxt.tjlearning.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Model.Query.ReplyPageQuery;
import com.tjxt.tjlearning.Model.Vo.ReplyVO;
import com.tjxt.tjlearning.Service.IInteractionReplyService;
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
@Tag(name = "互动问答相关接口")
@RestController
@RequestMapping("/v2/admin/replies")
@RequiredArgsConstructor
public class InteractionReplyAdminController {

    private final IInteractionReplyService replyService;

    /**
     * 处理隐藏回复。
     *
     * @param id 问题id
     * @param hidden 是否隐藏，true/false
     */
    @PreAuthorize("hasAuthority('learning:manage')") // 原：@PreAuthorize("hasRole('STAFF')")
    @Operation(description = "隐藏或显示评论")
    @PutMapping("/{id}/hidden/{hidden}")
    public void hiddenReply(
            @Parameter(description = "问题id", example = "1") @PathVariable("id") Long id,
            @Parameter(description = "是否隐藏，true/false", example = "true") @PathVariable("hidden") Boolean hidden
    ){
        replyService.hiddenReply(id, hidden);
    }

    /**
     * 分页查询回复。
     *
     * @param pageQuery 分页和筛选条件
     * @return 回复的分页结果
     */
    @Operation(description = "管理端分页查询回答或评论")
    @GetMapping("page")
    public PageDTO<ReplyVO> queryReplyPage(ReplyPageQuery pageQuery){
        return replyService.queryReplyPage(pageQuery, true);
    }

    /**
     * 按指定 ID查询回复。
     *
     * @param id 问题id
     * @return 回复
     */
    @Operation(description = "管理端根据id查询回答或评论")
    @GetMapping("{id}")
    public ReplyVO queryReplyById(@Parameter(description = "问题id", example = "1") @PathVariable("id") Long id){
        return replyService.queryReplyById(id);
    }
}
