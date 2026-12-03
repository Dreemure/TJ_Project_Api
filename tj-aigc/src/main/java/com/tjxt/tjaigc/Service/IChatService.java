package com.tjxt.tjaigc.Service;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 对话生成、停止与独立文本问答。
 */
public interface IChatService {
    /**
     * 开始一次会话生成，并以 SSE 向调用方发送结果。
     *
     * @param user 调用方传入的登录用户数据
     * @param sessionId 要继续的助手会话标识
     * @param question 用户输入的问题
     * @param regenerateMessageId 需要重新生成的回复标识，普通问答时可为空
     * @return 用于发送生成片段、完成信号和错误事件的 SSE 连接
     */
    SseEmitter chat(LoginUserDTO user, String sessionId, String question, String regenerateMessageId);

    /**
     * 停止指定用户会话中正在生成的回复。
     *
     * @param userId 用户ID
     * @param sessionId 会话标识
     */
    void stop(long userId, String sessionId);

    /**
     * 执行一次独立文本问答并返回完整回复。
     *
     * @param question 用户输入的问题
     * @return 模型生成的完整回复文本
     * @throws Exception 依赖服务调用或本次业务处理失败时
     */
    String chatText(String question) throws Exception;
}
