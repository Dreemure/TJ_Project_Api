package com.tjxt.tjaigc.Memory;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Entity.ChatSession;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** MySQL 是会话的最终记录，Redis 旧会话只在首次访问时导入。 */
@Repository
@RequiredArgsConstructor
public class MySqlChatSessionRepository {
    private final JdbcTemplate jdbc;

    public ChatSession find(long userId, String id) {
        return jdbc.query("""
                SELECT id, title, messages, updated_at FROM chat_session
                WHERE user_id = ? AND id = ? AND deleted = 0
                """, (row, index) -> session(row, true), userId, id).stream().findFirst().orElse(null);
    }

    public List<ChatSession> history(long userId) {
        return jdbc.query("""
                SELECT id, title, updated_at FROM chat_session
                WHERE user_id = ? AND deleted = 0 ORDER BY updated_at DESC, id DESC LIMIT 100
                """, (row, index) -> session(row, false), userId);
    }

    public void insert(long userId, ChatSession session) {
        jdbc.update("""
                INSERT INTO chat_session (user_id, id, title, messages, updated_at)
                VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE id = chat_session.id
                """, userId, session.getId(), session.getTitle(), JSON.toJSONString(session.getMessages()),
                session.getUpdatedAt());
    }

    public boolean update(long userId, ChatSession session, long previousUpdate) {
        return jdbc.update("""
                UPDATE chat_session SET title = ?, messages = ?, updated_at = ?
                WHERE user_id = ? AND id = ? AND updated_at = ? AND deleted = 0
                """, session.getTitle(), JSON.toJSONString(session.getMessages()), session.getUpdatedAt(),
                userId, session.getId(), previousUpdate) == 1;
    }

    public boolean delete(long userId, ChatSession session) {
        // 保留空标记，防止 Redis 旧副本在故障恢复后重新导入。
        return jdbc.update("""
                UPDATE chat_session SET deleted = 1, title = '', messages = JSON_ARRAY()
                WHERE user_id = ? AND id = ? AND updated_at = ? AND deleted = 0
                """, userId, session.getId(), session.getUpdatedAt()) == 1;
    }

    private ChatSession session(ResultSet row, boolean includeMessages) throws SQLException {
        ChatSession result = new ChatSession();
        result.setId(row.getString("id"));
        result.setTitle(row.getString("title"));
        result.setUpdatedAt(row.getLong("updated_at"));
        if (includeMessages) {
            List<Map<String, Object>> messages = new ArrayList<>();
            for (JSONObject message : JSON.parseArray(row.getString("messages"), JSONObject.class)) {
                messages.add(message);
            }
            result.setMessages(messages);
        }
        return result;
    }
}
