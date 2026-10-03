package com.tjxt.messageservice.Controller;

import com.tjxt.messageservice.Model.Dto.UserInboxDTO;
import com.tjxt.messageservice.Model.Dto.UserInboxFormDTO;
import com.tjxt.messageservice.Model.Query.UserInboxQuery;
import com.tjxt.messageservice.Service.IUserInboxService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * <p>
 * 用户通知记录 前端控制器
 * </p>
 */
@Tag(name = "用户收件箱接口")
@RestController
@RequestMapping("/v2/inboxes")
@RequiredArgsConstructor
public class UserInboxController {

    private final IUserInboxService inboxService;

    @PostMapping
    @Operation(summary = "发送私信")
    public Long sentMessageToUser(@RequestBody UserInboxFormDTO userInboxFormDTO){
        return inboxService.sentMessageToUser(userInboxFormDTO);
    }

    @Operation(summary = "分页查询收件箱")
    @GetMapping
    public PageDTO<UserInboxDTO> queryUserInBoxesPage(UserInboxQuery query){
        return inboxService.queryUserInBoxesPage(query);
    }
}

