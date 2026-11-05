package com.tjxt.tjaigc.Memory;

import static com.tjxt.tjaigc.Support.SessionKeys.session;

import com.alibaba.fastjson2.JSON;
import com.tjxt.tjaigc.Entity.ChatSession;

import lombok.RequiredArgsConstructor;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 会话存储与历史索引，过期策略统一放在这里。
 */
@Repository
@RequiredArgsConstructor
public class RedisChatSessionRepository {
    private static final Duration TTL = Duration.ofDays(30);
    private final StringRedisTemplate redis;

    public ChatSession find(long userId, String sessionId) {
        String value = redis.opsForValue().get(session(userId, sessionId));
        return value == null ? null : JSON.parseObject(value, ChatSession.class);
    }

    public void save(long userId, ChatSession chatSession) {
        redis.opsForValue()
                .set(session(userId, chatSession.getId()), JSON.toJSONString(chatSession), TTL);
        String index = historyKey(userId);
        redis.opsForZSet().add(index, chatSession.getId(), chatSession.getUpdatedAt());
        redis.expire(index, TTL);
    }

    public List<ChatSession> history(long userId) {
        Set<String> ids = redis.opsForZSet().reverseRange(historyKey(userId), 0, 99);
        List<ChatSession> result = new ArrayList<>();
        if (ids == null) {
            return result;
        }
        for (String id : ids) {
            ChatSession chatSession = find(userId, id);
            if (chatSession != null) {
                chatSession.setMessages(List.of());
                result.add(chatSession);
            }
        }
        return result;
    }

    public void delete(long userId, String sessionId) {
        redis.delete(session(userId, sessionId));
        redis.opsForZSet().remove(historyKey(userId), sessionId);
    }

    private String historyKey(long userId) {
        return "aigc:history:" + userId;
    }
}
