package com.tjxt.tjaigc;

import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Memory.MySqlChatSessionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SessionPersistenceTest {
    @Test
    void staleWritesAndLegacyImportsCannotRestoreDeletedSession() {
        var jdbc = new JdbcTemplate(new DriverManagerDataSource(
                "jdbc:h2:mem:aigc-session;MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("""
                CREATE TABLE chat_session (
                    user_id BIGINT, id CHAR(36), title VARCHAR(80), messages VARCHAR,
                    updated_at BIGINT, deleted TINYINT DEFAULT 0, PRIMARY KEY (user_id, id)
                )
                """);
        var repository = new MySqlChatSessionRepository(jdbc);
        var old = new ChatSession();
        old.setId("12345678-1234-1234-1234-123456789012");
        old.setUpdatedAt(1);
        old.setMessages(List.of(Map.of("role", "assistant", "content", "中文回复")));
        repository.insert(1, old);

        var session = repository.find(1, old.getId());
        assertEquals("中文回复", session.getMessages().getFirst().get("content"));
        assertNull(repository.find(2, old.getId()));
        session.setUpdatedAt(2);
        session.setTitle("更新标题");
        assertTrue(repository.update(1, session, 1));
        assertFalse(repository.update(1, old, 1));
        assertEquals("更新标题", repository.history(1).getFirst().getTitle());
        assertTrue(repository.delete(1, session));
        repository.insert(1, old);
        assertNull(repository.find(1, old.getId()));
        assertTrue(repository.history(1).isEmpty());
    }
}
