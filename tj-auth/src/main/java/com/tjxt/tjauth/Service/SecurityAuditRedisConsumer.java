package com.tjxt.tjauth.Service;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjauth.Config.AuditProperties;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Range;
import org.springframework.data.redis.connection.stream.Consumer;
import org.springframework.data.redis.connection.stream.MapRecord;
import org.springframework.data.redis.connection.stream.PendingMessage;
import org.springframework.data.redis.connection.stream.PendingMessages;
import org.springframework.data.redis.connection.stream.ReadOffset;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.connection.stream.StreamOffset;
import org.springframework.data.redis.connection.stream.StreamReadOptions;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 消费网关发布到 Redis Stream 的审计事件，落库成功后再确认。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityAuditRedisConsumer {

    private static final int PENDING_CHECK_EVERY = 30;

    private final StringRedisTemplate redisTemplate;
    private final SecurityAuditLogWriter auditLogWriter;
    private final AuditProperties auditProperties;

    private final String consumerName = "auth-" + UUID.randomUUID();
    private final AtomicLong ticks = new AtomicLong();
    private final AtomicLong failures = new AtomicLong();
    private volatile boolean groupReady;

    /**
     * 定时读取一批事件；积压消息由未确认认领兜底。
     */
    @Scheduled(fixedDelayString = "${tj.audit.redis.poll-interval-ms:1000}")
    public void poll() {
        AuditProperties.Redis redis = auditProperties.getRedis();
        if (!redis.isEnabled() || !ensureGroup()) {
            return;
        }
        try {
            StreamReadOptions options = StreamReadOptions.empty()
                    .count(Math.max(1, redis.getBatchSize()))
                    .block(Duration.ofMillis(Math.max(1, redis.getBlockTimeoutMs())));
            List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream().read(
                    Consumer.from(redis.getGroup(), consumerName),
                    options,
                    StreamOffset.create(redis.getStreamKey(), ReadOffset.lastConsumed()));
            handleRecords(redis.getStreamKey(), redis.getGroup(), records);
            if (ticks.incrementAndGet() % PENDING_CHECK_EVERY == 0) {
                recoverPending(redis);
            }
            failures.set(0);
        } catch (Exception e) {
            logFailure("poll", e);
        }
    }

    private boolean ensureGroup() {
        if (groupReady) {
            return true;
        }
        AuditProperties.Redis redis = auditProperties.getRedis();
        try {
            redisTemplate.execute((RedisCallback<String>) connection -> connection.streamCommands()
                    .xGroupCreate(redis.getStreamKey().getBytes(StandardCharsets.UTF_8),
                            redis.getGroup(), ReadOffset.from("0"), true));
            groupReady = true;
            return true;
        } catch (Exception e) {
            if (isBusyGroup(e)) {
                groupReady = true;
                return true;
            }
            logFailure("create group", e);
            return false;
        }
    }

    private void handleRecords(String streamKey, String group,
                               List<MapRecord<String, Object, Object>> records) {
        if (records == null || records.isEmpty()) {
            return;
        }
        List<SecurityAuditEvent> events = new ArrayList<>(records.size());
        List<String> ids = new ArrayList<>(records.size());
        for (MapRecord<String, Object, Object> record : records) {
            try {
                SecurityAuditEvent event = toEvent(record);
                if (event == null) {
                    acknowledge(streamKey, group, record.getId().getValue());
                } else {
                    events.add(event);
                    ids.add(record.getId().getValue());
                }
            } catch (Exception e) {
                log.warn("security audit stream record invalid id={}", record.getId(), e);
                acknowledge(streamKey, group, record.getId().getValue());
            }
        }
        if (!events.isEmpty() && auditLogWriter.persist(events)) {
            events.forEach(SecurityAudit::notify);
            acknowledge(streamKey, group, ids);
        }
    }

    private void recoverPending(AuditProperties.Redis redis) {
        PendingMessages pending = redisTemplate.opsForStream()
                .pending(redis.getStreamKey(), redis.getGroup(), Range.unbounded(), redis.getBatchSize());
        if (pending == null || pending.size() == 0) {
            return;
        }
        Duration idle = Duration.ofSeconds(Math.max(1, redis.getPendingIdleSeconds()));
        List<RecordId> ids = new ArrayList<>();
        for (PendingMessage message : pending) {
            if (message.getElapsedTimeSinceLastDelivery().compareTo(idle) >= 0) {
                ids.add(message.getId());
            }
        }
        if (ids.isEmpty()) {
            return;
        }
        List<MapRecord<String, Object, Object>> records = redisTemplate.opsForStream()
                .claim(redis.getStreamKey(), redis.getGroup(), consumerName, idle,
                        ids.toArray(RecordId[]::new));
        handleRecords(redis.getStreamKey(), redis.getGroup(), records);
    }

    private SecurityAuditEvent toEvent(MapRecord<String, Object, Object> record) {
        Object payload = record.getValue().get("payload");
        if (payload == null) {
            return null;
        }
        JSONObject json = JSON.parseObject(payload.toString());
        String event = json.getString("event");
        if (!StringUtils.hasText(event)) {
            return null;
        }
        long occurredAt = json.getLongValue("occurredAt");
        LocalDateTime time = occurredAt > 0
                ? LocalDateTime.ofInstant(Instant.ofEpochMilli(occurredAt), ZoneId.systemDefault())
                : LocalDateTime.now();
        return new SecurityAuditEvent(event, json.getString("account"), json.getString("detail"),
                json.getString("ip"), json.getString("userAgent"), time);
    }

    private void acknowledge(String streamKey, String group, String id) {
        acknowledge(streamKey, group, List.of(id));
    }

    private void acknowledge(String streamKey, String group, List<String> ids) {
        if (ids.isEmpty()) {
            return;
        }
        redisTemplate.opsForStream().acknowledge(streamKey, group, ids.toArray(String[]::new));
    }

    private static boolean isBusyGroup(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current.getMessage() != null && current.getMessage().contains("BUSYGROUP")) {
                return true;
            }
        }
        return false;
    }

    private void logFailure(String action, Exception error) {
        long count = failures.incrementAndGet();
        if (count == 1 || count % 60 == 0) {
            log.warn("security audit redis {} failed count={}", action, count, error);
        }
    }
}
