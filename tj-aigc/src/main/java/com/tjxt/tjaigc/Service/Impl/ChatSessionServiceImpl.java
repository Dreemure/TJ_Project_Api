package com.tjxt.tjaigc.Service.Impl;

import static com.tjxt.tjaigc.Support.SessionKeys.session;

import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Memory.RedisChatSessionRepository;
import com.tjxt.tjaigc.Memory.MySqlChatSessionRepository;
import com.tjxt.tjaigc.Service.IChatSessionService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;

/**
 * 处理会话读写规则，协调生成任务与改名、删除操作。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class ChatSessionServiceImpl implements IChatSessionService {
    private static final DefaultRedisScript<Long> RELEASE_LOCK =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1])"
                            + " else return 0 end",
                    Long.class);
    private final StringRedisTemplate redis;
    private final MySqlChatSessionRepository repository;
    private final RedisChatSessionRepository legacy;

    @Override
    public ChatSession create(long userId) {
        ChatSession session = new ChatSession();
        session.setId(UUID.randomUUID().toString());
        session.setUpdatedAt(System.currentTimeMillis());
        repository.insert(userId, session);
        return session;
    }

    @Override
    public ChatSession get(long userId, String sessionId) {
        session(userId, sessionId);
        ChatSession session = find(userId, sessionId);
        if (session == null) {
            throw new BadRequestException("会话不存在或已过期");
        }
        return session;
    }

    @Override
    public void save(long userId, ChatSession session) {
        long previous = session.getUpdatedAt();
        session.setUpdatedAt(Math.max(previous + 1, System.currentTimeMillis()));
        if (!repository.update(userId, session, previous)) {
            throw new BadRequestException(409, "会话已有更新，请重新打开后再试");
        }
    }

    @Override
    public List<ChatSession> history(long userId) {
        for (String id : legacyIds(userId)) {
            find(userId, id);
        }
        return repository.history(userId);
    }

    private ChatSession find(long userId, String id) {
        ChatSession result = repository.find(userId, id);
        if (result != null) return result;
        ChatSession old;
        try {
            old = legacy.find(userId, id);
        } catch (RuntimeException e) {
            log.debug("读取旧会话失败，暂未导入", e);
            return null;
        }
        if (old == null) return null;
        old.setId(id);
        repository.insert(userId, old);
        return repository.find(userId, id);
    }

    private Iterable<String> legacyIds(long userId) {
        try {
            return legacy.ids(userId);
        } catch (RuntimeException e) {
            log.debug("读取旧会话索引失败", e);
            return List.of();
        }
    }

    @Override
    public void delete(long userId, String sessionId) {
        mutate(
                userId,
                sessionId,
                () -> {
                    if (!repository.delete(userId, get(userId, sessionId))) {
                        throw new BadRequestException(409, "会话已有更新，请重新打开后再试");
                    }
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

    @Override
    public void feedback(long userId, String sessionId, String messageId, String vote) {
        session(userId, messageId);
        if (!List.of("up", "down", "report", "clear").contains(vote)) {
            throw new BadRequestException("不支持的反馈类型");
        }
        mutate(userId, sessionId, () -> {
            ChatSession session = get(userId, sessionId);
            var messages = session.getMessages();
            for (int i = 0; i < messages.size(); i++) {
                var message = messages.get(i);
                if (!messageId.equals(message.get("id")) || !"assistant".equals(message.get("role"))) continue;
                var updated = new LinkedHashMap<>(message);
                if ("clear".equals(vote)) updated.remove("feedback");
                else updated.put("feedback", vote);
                messages.set(i, updated);
                save(userId, session);
                return;
            }
            throw new BadRequestException("这条回复不存在");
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
