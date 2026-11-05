package com.tjxt.messageservice.Controller;

import com.tjxt.messageservice.Model.Dto.UserInboxDTO;
import com.tjxt.messageservice.Model.Dto.UserInboxFormDTO;
import com.tjxt.messageservice.Model.Query.UserInboxQuery;
import com.tjxt.messageservice.Service.IUserInboxService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前用户消息中心接口，提供列表、未读数和标记已读操作。
 * <p>经网关路径 /message/v2/inboxes 访问，响应由公共组件包装。
 */
@Tag(name = "用户收件箱接口", description = "消息中心：收件箱列表、标记已读、未读数、发送私信")
@RestController
@RequestMapping("/v2/inboxes")
@RequiredArgsConstructor
public class UserInboxController {

    private final IUserInboxService inboxService;

    /**
     * 发送私信（发送者是当前登录用户，收件人取表单里的 userId）。
     *
     * @param userInboxFormDTO 私信表单（userId / content 必填；bizId / bizType 可选，
     *                         只在对端需要"点开消息跳转到某个问答/笔记"时才传）
     * @return 新建的私信id
     */
    @PostMapping
    @Operation(summary = "发送私信")
    public Long sentMessageToUser(@Valid @RequestBody UserInboxFormDTO userInboxFormDTO) {
        return inboxService.sentMessageToUser(userInboxFormDTO);
    }

    /**
     * 分页查询当前登录用户的收件箱。
     *
     * @param query 分页 + 筛选（type / read / pageNo / pageSize）
     * @return 收件箱分页结果（已过期消息不返回）
     */
    @Operation(summary = "分页查询收件箱")
    @GetMapping
    public PageDTO<UserInboxDTO> queryUserInBoxesPage(@Valid UserInboxQuery query) {
        return inboxService.queryUserInBoxesPage(query);
    }

    /**
     * 标记单条消息已读（幂等）。
     *
     * <p>归属校验在 Service 里做：消息不属于当前登录用户时抛 403，不是静默成功。</p>
     *
     * @param id 收件箱消息id
     */
    @Operation(summary = "标记单条消息已读")
    @PutMapping("/{id}/read")
    public void markRead(
            @Parameter(description = "收件箱消息id", example = "1") @PathVariable("id") Long id) {
        inboxService.markRead(id);
    }

    /**
     * 把当前登录用户的全部未读消息标记为已读（幂等，没有未读时不报错）。
     */
    @Operation(summary = "全部标记已读")
    @PutMapping("/read-all")
    public void markAllRead() {
        inboxService.markAllRead();
    }

    /**
     * 查询当前登录用户的未读消息数（供消息中心红点/角标使用，不含已过期消息）。
     *
     * @return 未读条数
     */
    @Operation(summary = "查询未读消息数")
    @GetMapping("/unread-count")
    public Integer countUnread() {
        return inboxService.countUnread();
    }
}
