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
 * <p>
 * 用户通知记录 前端控制器（消息中心）
 * </p>
 *
 * <p><b>对外路径</b>：网关路由 id=message 是 {@code Path=/message/**} + {@code StripPrefix=1}
 * （见 docker/nacos/gateway-service.yaml），所以本类写 {@code /v2/inboxes}，
 * 前端访问 {@code http://网关:10010/message/v2/inboxes}（与 tj-remark 的 {@code /v2/likes} 同一套约定）。</p>
 *
 * <p><b>返回值为什么是裸类型</b>：tj-common 的 {@code WrapperResponseBodyAdvice} 会把非 {@code R} 的响应体
 * 自动包成 {@code R<T>}，Controller 里再手写 {@code R.ok(...)} 就会变成 {@code R<R<T>>}。</p>
 *
 * <p><b>路由顺序确认（无歧义）</b>：本类一共 5 个映射，按"路径段数"就能区分开：
 * <ul>
 *   <li>{@code POST /v2/inboxes}（2 段）</li>
 *   <li>{@code GET /v2/inboxes}（2 段）</li>
 *   <li>{@code GET /v2/inboxes/unread-count}（3 段，字面量）</li>
 *   <li>{@code PUT /v2/inboxes/read-all}（3 段，字面量）</li>
 *   <li>{@code PUT /v2/inboxes/{id}/read}（4 段）</li>
 * </ul>
 * {@code read-all} 与 {@code {id}/read} 段数不同（3 段 vs 4 段），Spring 的 PathPattern 不会互相匹配，
 * 因此 {@code read-all} 不会被 {@code {id}} 吃掉；{@code unread-count} 同理不会碰 {@code {id}/read}。
 * <b>但这层安全是脆弱的</b>：本类目前没有 {@code PUT /v2/inboxes/{id}} 这样的"3 段且末段是变量"的映射，
 * 一旦以后有人加了，{@code read-all} 与它同形（3 段），就会按"字面量优先于变量"的规则由 Spring 选字面量
 * —— 只要不写 {@code /{id}} 的单段变量映射，顺序怎么写都不会有问题；若非要加，请把字面量映射写在前面并补测试。</p>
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
