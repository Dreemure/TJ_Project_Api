package com.tjxt.tjcourse.Processor;

import com.tjxt.tjcourse.Service.Impl.CourseViewFlushService;
import com.tjxt.tjcourse.Utils.CourseViewCounter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 定时把 Redis 中的课程浏览量增量写入 MySQL。 */
@Slf4j
@Component
public class CourseViewFlushJob {

    private final CourseViewCounter counter;
    private final CourseViewFlushService flushService;
    private final int maxBatches;

    /**
     * 初始化课程浏览汇总落库任务所需的依赖与配置。
     *
     * @param counter 传入的计数
     * @param flushService 用于访问课程浏览汇总落库service的依赖
     * @param maxBatches 本次处理的最大批次数
     */
    public CourseViewFlushJob(CourseViewCounter counter, CourseViewFlushService flushService,
                              @Value("${tj.course.views.flush-max-batches:200}") int maxBatches) {
        if (maxBatches < 1 || maxBatches > 1000) {
            throw new IllegalArgumentException("tj.course.views.flush-max-batches 必须在 1~1000 之间");
        }
        this.counter = counter;
        this.flushService = flushService;
        this.maxBatches = maxBatches;
    }

    /**
     * 默认每分钟汇总一次。Redis 或 MySQL 暂时不可用时保留待处理增量，下一轮继续。
     */
    @Scheduled(
            fixedDelayString = "${tj.course.views.flush-interval:60s}",
            initialDelayString = "${tj.course.views.flush-initial-delay:30s}")
    public void flush() {
        String lockToken;
        try {
            lockToken = counter.tryAcquireFlushLock();
        } catch (RuntimeException ex) {
            log.warn("课程浏览量汇总任务无法获取 Redis 锁，本轮跳过", ex);
            return;
        }
        if (lockToken == null) {
            return;
        }

        try {
            counter.snapshotDirtyCounts(maxBatches);
            Map<Object, Object> pending = counter.pendingBatches(maxBatches);
            for (Map.Entry<Object, Object> entry : pending.entrySet()) {
                String batchId = String.valueOf(entry.getKey());
                String payload = String.valueOf(entry.getValue());
                PendingBatch batch = parseBatch(batchId, payload);
                if (batch == null) {
                    // 无法解析的数据不能自动删除，否则会造成静默丢量。
                    log.error("课程浏览量待处理批次格式错误，保留在 Redis，batchId={}, payload={}", batchId, payload);
                    continue;
                }
                try {
                    flushService.apply(batchId, batch.courseId(), batch.delta());
                    counter.acknowledge(batchId, payload);
                } catch (RuntimeException ex) {
                    // 当前批次保留，下一轮重试；已经提交过的批次会由 MySQL 唯一键识别并跳过。
                    log.warn("课程浏览量批次写入 MySQL 失败，保留在 Redis 重试，batchId={}", batchId, ex);
                }
            }
        } catch (RuntimeException ex) {
            log.warn("课程浏览量汇总失败，待处理增量会在下一轮重试", ex);
        } finally {
            try {
                counter.releaseFlushLock(lockToken);
            } catch (RuntimeException ex) {
                log.warn("课程浏览量汇总锁释放失败，锁会按 TTL 自动过期", ex);
            }
        }
    }

    private PendingBatch parseBatch(String batchId, String payload) {
        try {
            int separator = payload.indexOf('|');
            if (separator > 0 && separator < payload.length() - 1) {
                long courseId = Long.parseLong(payload.substring(0, separator));
                long delta = Long.parseLong(payload.substring(separator + 1));
                return courseId > 0 && delta > 0 ? new PendingBatch(courseId, delta) : null;
            }
            // 兼容本次改造前已经存在的 courseId -> delta 格式。
            long courseId = Long.parseLong(batchId);
            long delta = Long.parseLong(payload);
            return courseId > 0 && delta > 0 ? new PendingBatch(courseId, delta) : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private record PendingBatch(long courseId, long delta) {
    }
}
