package com.tjxt.tjcourse.Service.Impl;

import com.tjxt.tjcourse.Mapper.CourseMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 把一个 Redis 浏览量批次可靠地写入 MySQL。
 *
 * <p>批次登记和课程累计值更新必须在同一个事务里完成。批次重复时只登记一次，
 * 因此定时任务即使在提交后崩溃并重试，也不会重复增加浏览量。</p>
 */
@Slf4j
@Service
public class CourseViewFlushService {

    private final CourseMapper courseMapper;

    /**
     * 初始化课程浏览汇总落库所需的依赖与配置。
     *
     * @param courseMapper 用于访问课程mapper的依赖
     */
    public CourseViewFlushService(CourseMapper courseMapper) {
        this.courseMapper = courseMapper;
    }

    /**
     * 应用一个不可变浏览量批次。
     *
     * @param batchId Redis 批次号
     * @param courseId 课程 id
     * @param delta 本批次增加量
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void apply(String batchId, long courseId, long delta) {
        if (batchId == null || batchId.isBlank() || courseId <= 0 || delta <= 0) {
            throw new IllegalArgumentException("课程浏览量批次参数无效");
        }

        int inserted = courseMapper.insertViewFlushLog(batchId, courseId, delta);
        if (inserted == 0) {
            log.debug("课程浏览量批次已经处理，跳过重复累加，batchId={}", batchId);
            return;
        }

        int updated = courseMapper.incrementViewCount(courseId, delta);
        if (updated == 0) {
            // 课程已经删除时保留批次记录并确认 Redis，避免无效课程永久阻塞队列。
            log.info("课程不存在或已删除，丢弃浏览量批次，courseId={}, batchId={}", courseId, batchId);
        }
    }
}
