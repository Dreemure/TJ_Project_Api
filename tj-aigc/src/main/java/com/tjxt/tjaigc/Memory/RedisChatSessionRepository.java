package com.tjxt.tjaigc.Memory;

import static com.tjxt.tjaigc.Support.SessionKeys.session;

import com.alibaba.fastjson2.JSON;
import com.tjxt.tjaigc.Entity.ChatSession;

import lombok.RequiredArgsConstructor;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Set;

/**
 * 只读访问旧版 Redis 会话，供 MySQL 按需导入。
 */
@Repository
@RequiredArgsConstructor
public class RedisChatSessionRepository {
    private final StringRedisTemplate redis;

    /**
     * 查找Redis对话会话。
     *
     * @param userId 用户ID
     * @param sessionId 会话标识
     * @return 对话会话
     */
    public ChatSession find(long userId, String sessionId) {
        String value = redis.opsForValue().get(session(userId, sessionId));
        return value == null ? null : JSON.parseObject(value, ChatSession.class);
    }

    /**
     * 读取指定用户的会话 ID 集合。
     *
     * @param userId 用户ID
     * @return 符合条件的Redis对话会话ID列表列表
     */
    public Iterable<String> ids(long userId) {
        Set<String> ids = redis.opsForZSet().reverseRange(historyKey(userId), 0, 99);
        return ids == null ? List.of() : ids;
    }

    private String historyKey(long userId) {
        return "aigc:history:" + userId;
    }
}
