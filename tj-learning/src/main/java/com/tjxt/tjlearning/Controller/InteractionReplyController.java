package com.tjxt.tjlearning.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjlearning.Model.Dto.ReplyDTO;
import com.tjxt.tjlearning.Model.Query.ReplyPageQuery;
import com.tjxt.tjlearning.Model.Vo.ReplyVO;
import com.tjxt.tjlearning.Service.IInteractionReplyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 互动问题的回答或评论 前端控制器
 * </p>
 */
@RestController
@RequestMapping("/v2/replies")
@RequiredArgsConstructor
@Tag(name = "互动问答相关接口")
public class InteractionReplyController {

    private final IInteractionReplyService replyService;

    /**
     * 保存回复。
     *
     * @param replyDTO 调用方传入的回复数据
     */
    @Operation(description = "新增回答或评论")
    @PostMapping
    public void saveReply(@RequestBody ReplyDTO replyDTO) {
        replyService.saveReply(replyDTO);
    }

    /**
     * 分页查询回复。
     *
     * @param pageQuery 分页和筛选条件
     * @return 回复的分页结果
     */
    @Operation(description = "分页查询回答或评论")
    @GetMapping("page")
    public PageDTO<ReplyVO> queryReplyPage(ReplyPageQuery pageQuery){
        return replyService.queryReplyPage(pageQuery, false);
    }
}

