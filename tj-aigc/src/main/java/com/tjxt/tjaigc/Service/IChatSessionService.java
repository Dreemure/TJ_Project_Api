package com.tjxt.tjaigc.Service;

import com.tjxt.tjaigc.Entity.ChatSession;

import java.util.List;

/**
 * 按用户维护会话与历史记录。
 */
public interface IChatSessionService {
    ChatSession create(long userId);

    ChatSession get(long userId, String sessionId);

    void save(long userId, ChatSession session);

    List<ChatSession> history(long userId);

    void delete(long userId, String sessionId);

    void rename(long userId, String sessionId, String title);

    void feedback(long userId, String sessionId, String messageId, String vote);
}
