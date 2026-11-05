package com.tjxt.tjaigc.Service.Impl;

import static com.tjxt.tjaigc.Support.ChatEventSender.send;
import static com.tjxt.tjaigc.Support.ChatEventSender.sendQuietly;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;
import com.alibaba.fastjson2.JSONWriter;
import com.tjxt.tjaigc.Client.ModelClient;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Entity.ChatSession;
import com.tjxt.tjaigc.Service.IChatService;
import com.tjxt.tjaigc.Service.IChatSessionService;
import com.tjxt.tjaigc.Service.IKnowledgeService;
import com.tjxt.tjaigc.Support.ChatGenerationTask;
import com.tjxt.tjaigc.Support.SessionKeys;
import com.tjxt.tjaigc.Tools.AiToolExecutor;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 编排对话上下文、业务工具和回复生成，处理停止与记录保存。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatServiceImpl implements IChatService {
    private static final int MAX_TOOL_ROUNDS = 4;
    private static final int MEMORY_WINDOW = 20;
    private static final int MAX_SAVED_MESSAGES = 100;
    private static final Duration GENERATION_TIMEOUT = Duration.ofMinutes(3);
    private static final Duration LOCK_TTL = Duration.ofMinutes(5);
    private static final DefaultRedisScript<Long> RELEASE_LOCK =
            new DefaultRedisScript<>(
                    "if redis.call('get',KEYS[1]) == ARGV[1] then return redis.call('del',KEYS[1])"
                            + " else return 0 end",
                    Long.class);

    private final IChatSessionService sessions;
    private final StringRedisTemplate redis;
    private final ModelClient model;
    private final IKnowledgeService knowledge;
    private final AiToolExecutor tools;
    private final AiProperties properties;

    @Override
    public SseEmitter chat(LoginUserDTO user, String sessionId, String question) {
        validateQuestion(question);
        model.requireConfigured();
        long userId = user.getUserId();
        sessions.get(userId, sessionId);

        String key = SessionKeys.session(userId, sessionId);
        String runId = UUID.randomUUID().toString();
        acquireGeneration(key, runId);
        ChatSession session;
        try {
            // 加锁后再读一次，避免并发删除后恢复旧会话。
            session = sessions.get(userId, sessionId);
        } catch (RuntimeException e) {
            releaseGeneration(key, runId);
            throw e;
        }

        SseEmitter emitter = new SseEmitter(GENERATION_TIMEOUT.toMillis());
        AtomicBoolean cancelled = new AtomicBoolean();
        emitter.onCompletion(() -> cancelled.set(true));
        emitter.onTimeout(() -> cancelled.set(true));
        emitter.onError(error -> cancelled.set(true));

        ChatGenerationTask task =
                new ChatGenerationTask(
                        user, session, key, runId, emitter, cancelled, new StringBuilder());
        Thread worker = Thread.startVirtualThread(() -> generate(task, question));
        Thread.startVirtualThread(() -> watchCancellation(task, worker));
        return emitter;
    }

    @Override
    public void stop(long userId, String sessionId) {
        sessions.get(userId, sessionId);
        String key = SessionKeys.session(userId, sessionId);
        String runId = redis.opsForValue().get(key + ":run");
        if (runId != null) {
            redis.opsForValue().set(key + ":stop:" + runId, "1", LOCK_TTL);
        }
    }

    @Override
    public String chatText(String question) throws Exception {
        validateQuestion(question);
        Map<String, Object> request =
                Map.of(
                        "model", properties.getModel(),
                        "messages", List.of(Map.of("role", "user", "content", question)),
                        "stream", false);
        JSONObject response = model.json("/chat/completions", request);
        return response.getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content");
    }

    private void generate(ChatGenerationTask task, String question) {
        // 虚拟线程不会自动带入身份，两套用户上下文都要设置并在结束时清理。
        UserContext.set(task.user());
        com.tjxt.tjcommon.Utils.UserContext.setUser(task.user().getUserId());
        boolean failed = false;
        try {
            List<Map<String, Object>> messages = prepareMessages(task.session(), question);
            executeTools(task, messages);
            model.stream(
                    messages,
                    text -> {
                        checkCancelled(task);
                        task.output().append(text);
                        send(task.emitter(), "data", text);
                    });
        } catch (CancellationException ignored) {
            // 停止时仍保存已经输出的内容。
        } catch (Exception e) {
            failed = !task.cancelled().get();
            log.warn("AI 会话生成失败，sessionId={}", task.session().getId(), e);
            if (failed) {
                sendQuietly(task.emitter(), "error", "生成失败，请稍后重试");
            }
        } finally {
            // 清除中断标记后再写 Redis，否则停止操作可能中断记录保存。
            Thread.interrupted();
            try {
                if (!failed || !task.output().isEmpty()) {
                    saveReply(task, question);
                }
                finishGeneration(task);
            } finally {
                UserContext.clear();
                com.tjxt.tjcommon.Utils.UserContext.removeUser();
            }
        }
    }

    private List<Map<String, Object>> prepareMessages(ChatSession session, String question)
            throws Exception {
        String context = knowledge.context(question);
        String systemPrompt = properties.getSystemPrompt();
        if (!context.isEmpty()) {
            systemPrompt += "\n以下为检索资料：\n" + context;
        }
        List<Map<String, Object>> messages = new ArrayList<>();
        messages.add(Map.of("role", "system", "content", systemPrompt));
        List<Map<String, Object>> history = session.getMessages();
        // 只带最近一段历史，避免每轮请求的上下文不断增长。
        int start = Math.max(0, history.size() - MEMORY_WINDOW);
        messages.addAll(history.subList(start, history.size()));
        messages.add(Map.of("role", "user", "content", question));
        return messages;
    }

    private void executeTools(ChatGenerationTask task, List<Map<String, Object>> messages)
            throws Exception {
        // 限制工具调用轮数，避免模型反复调用而迟迟不生成回复。
        for (int round = 0; round < MAX_TOOL_ROUNDS; round++) {
            checkCancelled(task);
            JSONObject response = model.plan(messages, tools.definitions());
            JSONArray calls = response.getJSONArray("tool_calls");
            if (calls == null || calls.isEmpty()) {
                return;
            }
            messages.add(new LinkedHashMap<>(response));
            for (int i = 0; i < calls.size(); i++) {
                checkCancelled(task);
                executeTool(task, messages, calls.getJSONObject(i));
            }
        }
    }

    private void executeTool(
            ChatGenerationTask task, List<Map<String, Object>> messages, JSONObject call) {
        JSONObject function = call.getJSONObject("function");
        String name = function.getString("name");
        JSONObject arguments = JSON.parseObject(function.getString("arguments"));
        Object result = tools.execute(name, arguments);
        String json = JSON.toJSONString(result, JSONWriter.Feature.BrowserCompatible);
        send(task.emitter(), "param", Map.of("name", name, "data", JSON.parse(json)));
        // 将工具结果与调用 ID 配对回传，模型据此组织最终回答。
        messages.add(Map.of("role", "tool", "tool_call_id", call.getString("id"), "content", json));
    }

    private void saveReply(ChatGenerationTask task, String question) {
        ChatSession session = task.session();
        try {
            session.getMessages().add(Map.of("role", "user", "content", question));
            session.getMessages()
                    .add(Map.of("role", "assistant", "content", task.output().toString()));
            List<Map<String, Object>> messages = session.getMessages();
            if (messages.size() > MAX_SAVED_MESSAGES) {
                session.setMessages(
                        new ArrayList<>(
                                messages.subList(
                                        messages.size() - MAX_SAVED_MESSAGES, messages.size())));
            }
            if ("新会话".equals(session.getTitle())) {
                session.setTitle(question.substring(0, Math.min(30, question.length())));
            }
            sessions.save(task.user().getUserId(), session);
        } catch (Exception e) {
            log.warn("保存 AI 会话失败，sessionId={}", session.getId(), e);
            sendQuietly(task.emitter(), "error", "回复保存失败，请稍后重试");
        }
    }

    private void finishGeneration(ChatGenerationTask task) {
        try {
            releaseGeneration(task.key(), task.runId());
            redis.delete(task.key() + ":stop:" + task.runId());
        } catch (Exception e) {
            log.warn("清理 AI 生成状态失败，sessionId={}", task.session().getId(), e);
        }
        sendQuietly(task.emitter(), "stop", "");
        task.emitter().complete();
    }

    private void watchCancellation(ChatGenerationTask task, Thread worker) {
        // 即使模型暂时没有返回片段，也能响应停止请求和超时。
        long deadline = System.nanoTime() + GENERATION_TIMEOUT.toNanos();
        try {
            while (worker.isAlive()) {
                if (task.cancelled().get() || System.nanoTime() >= deadline || isStopped(task)) {
                    task.cancelled().set(true);
                    worker.interrupt();
                    return;
                }
                Thread.sleep(300);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            task.cancelled().set(true);
            worker.interrupt();
        }
    }

    private void acquireGeneration(String key, String runId) {
        Boolean acquired = redis.opsForValue().setIfAbsent(key + ":run", runId, LOCK_TTL);
        if (!Boolean.TRUE.equals(acquired)) {
            throw new BadRequestException("当前会话正在生成，请先停止或等待完成");
        }
    }

    private void releaseGeneration(String key, String runId) {
        // 按任务标识释放锁，避免误删其他任务持有的锁。
        redis.execute(RELEASE_LOCK, List.of(key + ":run"), runId);
    }

    private boolean isStopped(ChatGenerationTask task) {
        return Boolean.TRUE.equals(redis.hasKey(task.key() + ":stop:" + task.runId()));
    }

    private void checkCancelled(ChatGenerationTask task) {
        if (task.cancelled().get() || isStopped(task)) {
            throw new CancellationException();
        }
    }

    private void validateQuestion(String question) {
        if (question == null || question.isBlank() || question.length() > 4000) {
            throw new BadRequestException("问题须为 1 至 4000 字");
        }
    }
}
