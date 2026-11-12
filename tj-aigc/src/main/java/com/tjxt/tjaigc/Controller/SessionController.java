package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Service.IChatSessionService;
import com.tjxt.tjaigc.Support.CurrentUser;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import io.swagger.v3.oas.annotations.tags.Tag;

import lombok.RequiredArgsConstructor;

import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 当前用户的会话创建、历史查询和维护入口。
 */
@RestController
@RequestMapping("/session")
@Tag(name = "助手会话")
@RequiredArgsConstructor
public class SessionController {
    private final IChatSessionService sessionService;

    @PostMapping
    public ChatSession create() {
        return sessionService.create(CurrentUser.id());
    }

    @GetMapping("/hot")
    public List<String> examples() {
        CurrentUser.requireLogin();
        return List.of("我想学习 Java，应该从哪里开始？", "帮我推荐适合入门的课程", "如何制定每周学习计划？");
    }

    @GetMapping("/history")
    public List<ChatSession> history() {
        return sessionService.history(CurrentUser.id());
    }

    @GetMapping("/{id}")
    public List<Map<String, Object>> detail(@PathVariable String id) {
        return sessionService.get(CurrentUser.id(), id).getMessages();
    }

    @DeleteMapping("/history")
    public void delete(@RequestParam String sessionId) {
        sessionService.delete(CurrentUser.id(), sessionId);
    }

    @PutMapping("/history")
    public void rename(@RequestParam String sessionId, @RequestParam String title) {
        sessionService.rename(CurrentUser.id(), sessionId, title);
    }

    @PutMapping("/{id}/feedback")
    public void feedback(@PathVariable String id, @RequestBody Feedback form) {
        if (form.vote() == null) throw new BadRequestException("请选择反馈类型");
        sessionService.feedback(CurrentUser.id(), id, form.messageId(), form.vote());
    }

    public record Feedback(String messageId, String vote) {}
}
