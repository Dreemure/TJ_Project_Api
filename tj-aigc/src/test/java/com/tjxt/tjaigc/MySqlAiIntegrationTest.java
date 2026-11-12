package com.tjxt.tjaigc;

import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Client.ModelClient;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Memory.MySqlChatSessionRepository;
import com.tjxt.tjaigc.Service.IKnowledgeService.Draft;
import com.tjxt.tjaigc.Service.Impl.KnowledgeServiceImpl;
import com.tjxt.tjaigc.Support.AiContentGuard;
import com.tjxt.tjaigc.Support.AiUsage;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

@Tag("integration")
class MySqlAiIntegrationTest {
    @Test
    void runsAigcSchemaAndPersistsKnowledgeUsageAndReports() throws Exception {
        String url = System.getenv("TJ_AIGC_TEST_MYSQL_URL");
        assumeTrue(url != null && !url.isBlank());
        String user = System.getenv("TJ_AIGC_TEST_MYSQL_USER");
        String password = System.getenv("TJ_AIGC_TEST_MYSQL_PASSWORD");
        String database = "tj_aigc_test_" + UUID.randomUUID().toString().replace("-", "");
        var server = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        server.execute("CREATE DATABASE " + database + " DEFAULT CHARACTER SET utf8mb4");
        try {
            var jdbc = new JdbcTemplate(new DriverManagerDataSource(url + "/" + database, user, password));
            String sql = Files.readString(Path.of("../db/schema.sql"));
            String tables = sql.substring(sql.indexOf("CREATE TABLE IF NOT EXISTS chat_session"));
            for (String statement : tables.split(";")) {
                if (!statement.isBlank()) jdbc.execute(statement);
            }

            var properties = new AiProperties();
            properties.setTokenPrices(Map.of("mock", new AiProperties.TokenPrice(BigDecimal.ONE, BigDecimal.TEN)));
            var redis = mock(StringRedisTemplate.class, RETURNS_DEEP_STUBS);
            var model = mock(ModelClient.class);
            when(model.embed(anyString())).thenReturn(List.of(1.0, 0.0));
            var knowledge = new KnowledgeServiceImpl(redis, jdbc, model, properties, new AiContentGuard(properties));
            knowledge.save(null, new Draft("学习资料", "课程讲义", "第一版正文", 0));
            var draft = knowledge.documents(0, 20).getFirst();
            assertTrue(knowledge.search("问题").isEmpty());
            knowledge.publish(draft.id(), draft.version());
            var published = knowledge.documents(0, 20).getFirst();
            knowledge.save(published.id(), new Draft("新版标题", "", "第二版正文", published.version()));
            assertEquals("第一版正文", knowledge.search("问题").getFirst().text());
            var next = knowledge.documents(0, 20).getFirst();
            knowledge.publish(next.id(), next.version());
            assertEquals("第二版正文", knowledge.search("问题").getFirst().text());
            knowledge.delete(next.id());
            assertTrue(knowledge.search("问题").isEmpty());

            var sessions = new MySqlChatSessionRepository(jdbc);
            var session = new ChatSession();
            session.setId(UUID.randomUUID().toString());
            session.setUpdatedAt(1);
            session.setMessages(List.of(Map.of("role", "assistant", "id", UUID.randomUUID().toString(),
                    "content", "测试举报", "feedback", "report")));
            sessions.insert(1, session);
            sessions.insert(1, session);
            assertEquals(1, sessions.history(1).size());
            var usage = new AiUsage(redis, jdbc, new SimpleMeterRegistry(), properties);
            assertEquals("测试举报", usage.reports().getFirst().get("excerpt"));
            var tokens = JSONObject.of("prompt_tokens", 40, "completion_tokens", 20);
            usage.record(1, "stream", "mock", "success", System.nanoTime(), tokens);
            usage.record(1, "stream", "mock", "success", System.nanoTime(), tokens);
            var total = usage.totals().getFirst();
            assertEquals("2", total.get("calls").toString());
            assertEquals(0, new BigDecimal("0.000480").compareTo((BigDecimal) total.get("estimatedCny")));
        } finally {
            // 只清理本测试通过 UUID 创建的独立库。
            server.execute("DROP DATABASE " + database);
        }
    }
}
