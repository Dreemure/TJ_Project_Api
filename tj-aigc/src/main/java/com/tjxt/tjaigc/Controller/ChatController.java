package com.tjxt.tjaigc.Controller;

import com.tjxt.tjaigc.Model.Dto.ChatFormDTO;
import com.tjxt.tjaigc.Service.IChatService;
import com.tjxt.tjaigc.Support.CurrentUser;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.servlet.http.HttpServletResponse;

import lombok.RequiredArgsConstructor;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * 对话接口，负责接收问题和返回生成结果。
 */
@RestController
@RequestMapping("/chat")
@Tag(name = "学习助手对话")
@RequiredArgsConstructor
public class ChatController {
    private final IChatService chatService;

    @Operation(summary = "流式生成学习助手回复")
    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@RequestBody ChatFormDTO form, HttpServletResponse response) {
        // 关闭代理缓冲，让生成片段及时到达前端。
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        return chatService.chat(CurrentUser.requireLogin(), form.sessionId(), form.question(), form.regenerateMessageId());
    }

    @Operation(summary = "停止生成助手回复")
    @PostMapping("/stop")
    public void stop(@RequestParam String sessionId) {
        chatService.stop(CurrentUser.id(), sessionId);
    }

    @Operation(summary = "生成学习助手文本回复")
    @PostMapping("/text")
    public String text(@RequestBody String question) throws Exception {
        CurrentUser.requireLogin();
        return chatService.chatText(question);
    }

    @Operation(summary = "查询助手提问模板")
    @GetMapping("/templates")
    public Map<String, List<String>> templates() {
        CurrentUser.requireLogin();
        return Map.of("templates", List.of("解释知识点", "制定学习计划", "推荐课程"));
    }
}
