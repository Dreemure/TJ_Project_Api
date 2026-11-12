package com.tjxt.tjaigc.Service;

import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;

import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 对话生成、停止与独立文本问答。
 */
public interface IChatService {
    SseEmitter chat(LoginUserDTO user, String sessionId, String question, String regenerateMessageId);

    void stop(long userId, String sessionId);

    String chatText(String question) throws Exception;
}
