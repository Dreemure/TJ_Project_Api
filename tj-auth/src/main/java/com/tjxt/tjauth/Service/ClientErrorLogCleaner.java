package com.tjxt.tjauth.Service;

import com.tjxt.tjauth.Config.ClientErrorProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 前端错误日志保留期清理任务。
 * <p>
 * 按 {@code tj.client-error.retention-days}（默认 30 天）分批删除
 * {@code created_at < now - retentionDays} 的行，每批 {@code batch-size} 行，
 * 单轮最多 {@code max-batches-per-run} 批，避免一次删太多锁表。
 * 用 cron 触发（默认每天 03:45），不在启动时执行，因此不会阻塞应用启动；
 * 整体 try/catch，失败只 WARN，下一轮继续。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClientErrorLogCleaner {

    private final IClientErrorLogService clientErrorLogService;
    private final ClientErrorProperties properties;
    private final ClientErrorLogMetrics metrics;

    /**
     * 按配置的保留期清理过期前端错误日志，并刷新表规模指标。
     */
    @Scheduled(cron = "${tj.client-error.cleanup-cron:0 45 3 * * ?}")
    public void cleanup() {
        int retentionDays = Math.max(1, properties.getRetentionDays());
        LocalDateTime threshold = LocalDateTime.now().minusDays(retentionDays);
        int batchSize = Math.max(1, properties.getBatchSize());
        int maxBatches = Math.max(1, properties.getMaxBatchesPerRun());
        long deleted = 0L;
        try {
            for (int i = 0; i < maxBatches; i++) {
                int count = clientErrorLogService.deleteBefore(threshold, batchSize);
                deleted += count;
                if (count < batchSize) {
                    // 不满一批说明已删完，提前结束，避免空跑后续批次
                    break;
                }
            }
            log.info("client error log cleanup done retentionDays={} threshold={} deleted={}",
                    retentionDays, threshold, deleted);
            metrics.recordCleanup(deleted);
        } catch (Exception e) {
            log.warn("client error log cleanup failed retentionDays={} threshold={} deleted={}",
                    retentionDays, threshold, deleted, e);
        }
    }
}
