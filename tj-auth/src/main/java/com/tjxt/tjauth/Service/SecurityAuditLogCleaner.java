package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.AuditProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 审计日志保留期清理任务：分批删除过期数据，失败只告警。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SecurityAuditLogCleaner {

    private final ISecurityAuditLogService auditLogService;
    private final AuditProperties auditProperties;

    /**
     * 按配置天数清理过期审计日志。
     */
    @Scheduled(cron = "${tj.audit.retention.cleanup-cron:0 30 3 * * ?}")
    public void cleanup() {
        AuditProperties.Retention retention = auditProperties.getRetention();
        LocalDateTime threshold = LocalDateTime.now().minusDays(Math.max(1, retention.getDays()));
        int batchSize = Math.max(1, retention.getBatchSize());
        int maxBatches = Math.max(1, retention.getMaxBatchesPerRun());
        long deleted = 0;
        try {
            for (int i = 0; i < maxBatches; i++) {
                int count = auditLogService.deleteBefore(threshold, batchSize);
                deleted += count;
                if (count < batchSize) {
                    break;
                }
            }
            log.info("security audit cleanup done threshold={} deleted={}", threshold, deleted);
        } catch (Exception e) {
            log.warn("security audit cleanup failed threshold={} deleted={}", threshold, deleted, e);
        }
    }
}
