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

    /**
     * 以 SSE 流式返回学习助手回复，并关闭代理缓冲。
     *
     * @param form 提交的对话表单信息
     * @param response 当前 HTTP 响应，用于关闭 SSE 代理缓冲
     * @return 用于发送生成片段、完成信号和错误事件的 SSE 连接
     */
    @Operation(summary = "流式生成学习助手回复")
    @PostMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter chat(@RequestBody ChatFormDTO form, HttpServletResponse response) {
        // 关闭代理缓冲，让生成片段及时到达前端。
        response.setHeader("X-Accel-Buffering", "no");
        response.setHeader("Cache-Control", "no-cache");
        return chatService.chat(CurrentUser.requireLogin(), form.sessionId(), form.question(), form.regenerateMessageId());
    }

    /**
     * 请求停止当前用户指定会话的生成任务。
     *
     * @param sessionId 会话标识
     */
    @Operation(summary = "停止生成助手回复")
    @PostMapping("/stop")
    public void stop(@RequestParam String sessionId) {
        chatService.stop(CurrentUser.id(), sessionId);
    }

    /**
     * 为登录用户生成一次独立的文本回答。
     *
     * @param question 用户输入的问题
     * @return 模型生成的完整回复文本
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    @Operation(summary = "生成学习助手文本回复")
    @PostMapping("/text")
    public String text(@RequestBody String question) throws Exception {
        CurrentUser.requireLogin();
        return chatService.chatText(question);
    }

    /**
     * 返回登录用户可直接使用的提问模板。
     *
     * @return 以 templates 字段返回预设提问模板列表
     */
    @Operation(summary = "查询助手提问模板")
    @GetMapping("/templates")
    public Map<String, List<String>> templates() {
        CurrentUser.requireLogin();
        return Map.of("templates", List.of("解释知识点", "制定学习计划", "推荐课程"));
    }
}
