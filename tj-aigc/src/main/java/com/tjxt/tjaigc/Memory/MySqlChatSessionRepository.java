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

    /**
     * 按用户和会话 ID 查询未删除的会话详情，并读取消息。
     *
     * @param userId 会话所属用户 ID
     * @param id 会话 ID
     * @return 包含消息的会话详情，无匹配记录时返回 {@code null}
     */
    public ChatSession find(long userId, String id) {
        return jdbc.query("""
                SELECT id, title, messages, updated_at FROM chat_session
                WHERE user_id = ? AND id = ? AND deleted = 0
                """, (row, index) -> session(row, true), userId, id).stream().findFirst().orElse(null);
    }

    /**
     * 读取用户最近更新的会话摘要，最多返回 100 条。
     *
     * @param userId 会话所属用户 ID
     * @return 按更新时间倒序排列的未删除会话摘要，每条只读取 ID、标题和更新时间
     */
    public List<ChatSession> history(long userId) {
        return jdbc.query("""
                SELECT id, title, updated_at FROM chat_session
                WHERE user_id = ? AND deleted = 0 ORDER BY updated_at DESC, id DESC LIMIT 100
                """, (row, index) -> session(row, false), userId);
    }

    /**
     * 插入新会话或导入旧会话。相同用户和会话 ID 的记录已存在时保留原有内容。
     *
     * @param userId 会话所属用户 ID
     * @param session 要写入的会话，包含 ID、标题、消息和更新时间
     */
    public void insert(long userId, ChatSession session) {
        jdbc.update("""
                INSERT INTO chat_session (user_id, id, title, messages, updated_at)
                VALUES (?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE id = chat_session.id
                """, userId, session.getId(), session.getTitle(), JSON.toJSONString(session.getMessages()),
                session.getUpdatedAt());
    }

    /**
     * 在更新时间仍匹配时更新会话，避免覆盖并发修改。
     *
     * @param userId 会话所属用户 ID
     * @param session 包含新标题、新消息和新更新时间的会话
     * @param previousUpdate 调用方先前读取到的更新时间，用于匹配数据库中的旧值
     * @return 更新一行时为 {@code true}，会话缺失、已删除或更新时间已变化时为 {@code false}
     */
    public boolean update(long userId, ChatSession session, long previousUpdate) {
        return jdbc.update("""
                UPDATE chat_session SET title = ?, messages = ?, updated_at = ?
                WHERE user_id = ? AND id = ? AND updated_at = ? AND deleted = 0
                """, session.getTitle(), JSON.toJSONString(session.getMessages()), session.getUpdatedAt(),
                userId, session.getId(), previousUpdate) == 1;
    }

    /**
     * 标记会话已删除并清空标题和消息，保留记录以阻止 Redis 旧副本重新导入。
     *
     * @param userId 会话所属用户 ID
     * @param session 要删除的会话，使用其 ID 和读取时的更新时间匹配记录
     * @return 更新一行时为 {@code true}，会话缺失、已删除或更新时间已变化时为 {@code false}
     */
    public boolean delete(long userId, ChatSession session) {
        return jdbc.update("""
                UPDATE chat_session SET deleted = 1, title = '', messages = JSON_ARRAY()
                WHERE user_id = ? AND id = ? AND updated_at = ? AND deleted = 0
                """, userId, session.getId(), session.getUpdatedAt()) == 1;
    }

    /**
     * 将数据库中的一行转换为会话，只有详情查询需要解析消息 JSON。
     *
     * @param row 已定位到会话记录的查询结果
     * @param includeMessages 查询是否包含 {@code messages} 列
     * @return 根据所选列组装的会话
     * @throws SQLException 无法从结果集读取所需列时
     */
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
