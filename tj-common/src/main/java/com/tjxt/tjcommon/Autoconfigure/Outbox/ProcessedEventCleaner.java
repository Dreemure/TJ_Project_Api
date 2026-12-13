package com.tjxt.tjcommon.Autoconfigure.Outbox;

import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.LocalDateTime;

/**
 * processed_event 过期清理：按 {@code tj.outbox.processed-retention-days} 保留天数分批删除。
 * <p>默认保留 7 天，0 表示关闭；每天 04:20 触发（{@code tj.outbox.processed-cleanup-cron} 可改）。
 * 单批 1000 条、单次最多 100 批，避免长事务/大锁。</p>
 */
@Slf4j
public class ProcessedEventCleaner {

    /** 单批删除条数。 */
    static final int BATCH_SIZE = 1000;
    /** 单次任务最多执行批次。 */
    static final int MAX_ROUNDS = 100;

    private final ProcessedEventMapper processedEventMapper;
    private final int retentionDays;
    private final Clock clock;

    public ProcessedEventCleaner(ProcessedEventMapper processedEventMapper, int retentionDays) {
        this(processedEventMapper, retentionDays, Clock.systemDefaultZone());
    }

    public ProcessedEventCleaner(ProcessedEventMapper processedEventMapper, int retentionDays, Clock clock) {
        this.processedEventMapper = processedEventMapper;
        this.retentionDays = retentionDays;
        this.clock = clock;
    }

    /**
     * 清理 processed_at 早于「当前时间 - retentionDays」的记录。
     * <p>0 或负数表示关闭，直接返回；每批提交一次，删除到不满一批或达到 100 批为止。</p>
     */
    @Scheduled(cron = "${tj.outbox.processed-cleanup-cron:0 20 4 * * ?}")
    public void clean() {
        if (retentionDays <= 0) {
            log.debug("processed_event 清理已关闭（tj.outbox.processed-retention-days=0）");
            return;
        }
        LocalDateTime cutoff = LocalDateTime.now(clock).minusDays(retentionDays);
        int total = 0;
        int rounds = 0;
        int deleted;
        do {
            deleted = processedEventMapper.deleteBefore(cutoff, BATCH_SIZE);
            total += deleted;
            rounds++;
        } while (deleted == BATCH_SIZE && rounds < MAX_ROUNDS);
        if (total > 0) {
            log.info("processed_event 清理完成：删除 {} 条，保留 {} 天，截止 {}", total, retentionDays, cutoff);
        }
        if (deleted == BATCH_SIZE && rounds >= MAX_ROUNDS) {
            log.warn("processed_event 清理达到单轮上限 {} 批，剩余记录留待下次", MAX_ROUNDS);
        }
    }
}
