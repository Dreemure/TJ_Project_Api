package com.tjxt.tjaigc.Service.Impl;

import static com.tjxt.tjaigc.Support.SessionKeys.session;

import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Memory.RedisChatSessionRepository;
import com.tjxt.tjaigc.Service.IChatSessionService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * 处理会话读写规则，协调生成任务与改名、删除操作。
 */
@Service
@RequiredArgsConstructor
public class ChatSessionServiceImpl implements IChatSessionService {
    private static final DefaultRedisScript<Long> RELEASE_LOCK =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1])"
                            + " else return 0 end",
                    Long.class);
    private final StringRedisTemplate redis;
    private final RedisChatSessionRepository repository;

    @Override
    public ChatSession create(long userId) {
        ChatSession session = new ChatSession();
        session.setId(UUID.randomUUID().toString());
        save(userId, session);
        return session;
    }

    @Override
    public ChatSession get(long userId, String sessionId) {
        ChatSession session = repository.find(userId, sessionId);
        if (session == null) {
            throw new BadRequestException("会话不存在或已过期");
        }
        return session;
    }

    @Override
    public void save(long userId, ChatSession session) {
        session.setUpdatedAt(System.currentTimeMillis());
        repository.save(userId, session);
    }

    @Override
    public List<ChatSession> history(long userId) {
        return repository.history(userId);
    }

    @Override
    public void delete(long userId, String sessionId) {
        mutate(
                userId,
                sessionId,
                () -> {
                    get(userId, sessionId);
                    repository.delete(userId, sessionId);
                });
    }

    @Override
    public void rename(long userId, String sessionId, String title) {
        if (title == null || title.isBlank() || title.length() > 80) {
            throw new BadRequestException("标题须为 1 至 80 字");
        }
        mutate(
                userId,
                sessionId,
                () -> {
                    ChatSession session = get(userId, sessionId);
                    session.setTitle(title.strip());
                    save(userId, session);
                });
    }

    /**
     * 与生成任务共用会话锁，防止改名、删除覆盖正在保存的消息。
     */
    private void mutate(long userId, String sessionId, Runnable action) {
        String lockKey = session(userId, sessionId) + ":run";
        String token = UUID.randomUUID().toString();
        Boolean acquired = redis.opsForValue().setIfAbsent(lockKey, token, Duration.ofSeconds(30));
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BadRequestException("会话正在使用，请稍后重试");
        }
        try {
            action.run();
        } finally {
            redis.execute(RELEASE_LOCK, List.of(lockKey), token);
        }
    }
}
