package com.tjxt.tjcourse.Handler;

import com.tjxt.tjcourse.Mapper.CourseMapper;
import com.tjxt.tjcourse.Utils.CourseViewCounter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/** 定时把 Redis 中的课程浏览量增量写入 MySQL。 */
@Slf4j
@Component
public class CourseViewFlushJob {

    private final CourseViewCounter counter;
    private final CourseMapper courseMapper;

    public CourseViewFlushJob(CourseViewCounter counter, CourseMapper courseMapper) {
        this.counter = counter;
        this.courseMapper = courseMapper;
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
            counter.snapshotDirtyCounts();
            Map<Object, Object> pending = counter.pendingCounts();
            for (Map.Entry<Object, Object> entry : pending.entrySet()) {
                Long courseId = parseLong(entry.getKey());
                Long delta = parseLong(entry.getValue());
                if (courseId == null || delta == null || delta <= 0) {
                    if (courseId != null) {
                        counter.acknowledge(String.valueOf(courseId), delta == null ? 0 : delta);
                    }
                    continue;
                }
                int updated = courseMapper.incrementViewCount(courseId, delta);
                // 课程被删除时也确认掉增量，避免一个无效课程永久阻塞汇总任务。
                if (updated == 1 || updated == 0) {
                    counter.acknowledge(String.valueOf(courseId), delta);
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

    private Long parseLong(Object value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException ex) {
            return null;
        }
    }
}
