package com.tjxt.tjgateway.Audit;

import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;
import com.tjxt.tjcommon.Security.SecurityAuditListener;
import com.tjxt.tjgateway.Config.SecurityAuditRedisProperties;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.stream.RecordId;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 网关安全事件发布器：WebFlux 无数据源，事件写入 Redis Stream 由 auth 消费落库。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityAuditRedisPublisher implements SecurityAuditListener {

    private final ReactiveStringRedisTemplate redisTemplate;
    private final SecurityAuditRedisProperties properties;
    private final AtomicLong published = new AtomicLong();
    private final AtomicLong errors = new AtomicLong();

    @PostConstruct
    public void register() {
        SecurityAudit.addListener(this);
    }

    @PreDestroy
    public void unregister() {
        SecurityAudit.removeListener(this);
    }

    @Override
    public void onAuditEvent(SecurityAuditEvent event) {
        if (!properties.isEnabled()) {
            return;
        }
        JSONObject payload = new JSONObject();
        payload.put("event", event.event());
        payload.put("account", event.account());
        payload.put("detail", event.detail());
        payload.put("ip", event.ip());
        payload.put("userAgent", event.userAgent());
        payload.put("occurredAt", event.occurredAt() == null
                ? System.currentTimeMillis()
                : event.occurredAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        redisTemplate.opsForStream()
                .add(properties.getStreamKey(), Map.of("payload", payload.toJSONString()))
                .subscribe(this::afterAdd, this::onError);
    }

    private void afterAdd(RecordId recordId) {
        long count = published.incrementAndGet();
        if (properties.getMaxLen() > 0 && properties.getTrimEvery() > 0
                && count % properties.getTrimEvery() == 0) {
            redisTemplate.opsForStream()
                    .trim(properties.getStreamKey(), properties.getMaxLen(), true)
                    .subscribe(ignored -> {
                    }, this::onError);
        }
    }

    private void onError(Throwable error) {
        long count = errors.incrementAndGet();
        if (count == 1 || count % 100 == 0) {
            log.warn("security audit event publish failed count={}", count, error);
        }
    }
}
