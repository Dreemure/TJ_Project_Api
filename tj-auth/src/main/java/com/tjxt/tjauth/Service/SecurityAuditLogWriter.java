package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.AuditProperties;
import com.tjxt.tjauth.Entity.SecurityAuditLog;
import com.tjxt.tjcommon.Security.SecurityAudit;
import com.tjxt.tjcommon.Security.SecurityAuditEvent;
import com.tjxt.tjcommon.Security.SecurityAuditListener;
import com.tjxt.tjcommon.Utils.WebUtils;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 安全审计落库写入器：有界队列缓冲、定时批量写入，失败只记日志不阻塞主流程。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityAuditLogWriter implements SecurityAuditListener {

    private final ISecurityAuditLogService auditLogService;
    private final AuditProperties auditProperties;
    private final MeterRegistry meterRegistry;

    private final AtomicLong droppedCount = new AtomicLong();
    private BlockingQueue<SecurityAuditEvent> queue;
    private Counter persistFailures;
    private Counter dropped;

    @PostConstruct
    void init() {
        int capacity = Math.max(1, auditProperties.getWriter().getQueueCapacity());
        queue = new ArrayBlockingQueue<>(capacity);
        persistFailures = Counter.builder("security.audit.persist.failures")
                .description("审计日志落库失败次数")
                .register(meterRegistry);
        dropped = Counter.builder("security.audit.events.dropped")
                .description("审计事件队列溢出丢弃次数")
                .register(meterRegistry);
        SecurityAudit.addListener(this);
    }

    @PreDestroy
    void destroy() {
        SecurityAudit.removeListener(this);
        flush();
    }

    @Override
    public void onAuditEvent(SecurityAuditEvent event) {
        SecurityAuditEvent enriched = enrich(event);
        if (!queue.offer(enriched)) {
            dropped.increment();
            long count = droppedCount.incrementAndGet();
            if (count == 1 || count % 100 == 0) {
                log.warn("security audit queue full, event dropped event={} dropped={}", event.event(), count);
            }
        }
    }

    /**
     * 定时把队列中的事件批量写入数据库。
     */
    @Scheduled(fixedDelayString = "${tj.audit.writer.flush-interval-ms:2000}")
    public void flush() {
        int batchSize = Math.max(1, auditProperties.getWriter().getBatchSize());
        List<SecurityAuditEvent> batch = new ArrayList<>(batchSize);
        queue.drainTo(batch, batchSize);
        if (!batch.isEmpty()) {
            persist(batch);
        }
    }

    /**
     * 脱敏并批量落库，失败返回 false 供 Redis 消费者保留未确认消息。
     *
     * @param events 待落库事件
     * @return 是否全部写入成功
     */
    public boolean persist(List<SecurityAuditEvent> events) {
        if (events == null || events.isEmpty()) {
            return true;
        }
        try {
            List<SecurityAuditLog> logs = events.stream()
                    .map(SecurityAuditSanitizer::toEntity)
                    .toList();
            auditLogService.saveBatch(logs);
            return true;
        } catch (Exception e) {
            persistFailures.increment();
            log.error("security audit persist failed count={}", events.size(), e);
            return false;
        }
    }

    private SecurityAuditEvent enrich(SecurityAuditEvent event) {
        try {
            if (WebUtils.getRequest() == null) {
                return event;
            }
            return event.withRequest(WebUtils.getRemoteAddr(), WebUtils.getHeader("User-Agent"));
        } catch (Exception e) {
            return event;
        }
    }
}
