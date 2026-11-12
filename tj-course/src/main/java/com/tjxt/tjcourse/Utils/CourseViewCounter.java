package com.tjxt.tjcourse.Utils;

import com.tjxt.tjcourse.Constants.CourseCacheKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 课程浏览量计数器。
 *
 * <p>浏览量是高频写入，先写 Redis 计数，避免每次打开详情都更新 MySQL。
 * Lua 让「自增」在 Redis 内完成，后续如果增加去重或采样规则，也能继续放在同一个原子操作里。</p>
 */
@Slf4j
@Component
public class CourseViewCounter {

    private static final Duration FLUSH_LOCK_TTL = Duration.ofSeconds(90);

    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            "redis.call('SADD', KEYS[2], ARGV[1]); return redis.call('INCRBY', KEYS[1], 1)",
            Long.class);

    private static final DefaultRedisScript<Long> SNAPSHOT_SCRIPT = new DefaultRedisScript<>("""
            local value = redis.call('GET', KEYS[1])
            if not value then
                redis.call('SREM', KEYS[2], ARGV[1])
                return 0
            end
            -- 每次转移都生成一个不可变批次。不能按 courseId 合并，
            -- 否则 MySQL 成功后 Redis 确认前的新浏览量会和旧批次混在一起，
            -- 重试时无法判断哪些数据已经落库。
            redis.call('HSET', KEYS[3], ARGV[2], ARGV[1] .. '|' .. value)
            redis.call('DEL', KEYS[1])
            redis.call('SREM', KEYS[2], ARGV[1])
            return tonumber(value)
            """, Long.class);

    private static final DefaultRedisScript<Long> ACK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('HGET', KEYS[1], ARGV[1]) == ARGV[2] then
                return redis.call('HDEL', KEYS[1], ARGV[1])
            end
            return 0
            """, Long.class);

    private static final DefaultRedisScript<Long> RELEASE_LOCK_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    public CourseViewCounter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 增加一次课程浏览量。
     *
     * @param courseId 课程 id
     * @return 本次 Redis 活跃计数；Redis 暂时不可用时返回 0，详情接口仍可用，但这次浏览不会被虚报为已记录
     */
    public long increment(Long courseId) {
        if (courseId == null) {
            return 0L;
        }
        try {
            Long value = redisTemplate.execute(
                    INCREMENT_SCRIPT,
                    List.of(
                            CourseCacheKeys.courseViewCount(courseId),
                            CourseCacheKeys.courseViewDirtySet()),
                    String.valueOf(courseId));
            return value == null ? 0L : value;
        } catch (RuntimeException ex) {
            log.warn("课程浏览量写入 Redis 失败，courseId={}", courseId, ex);
            return 0L;
        }
    }

    /**
     * 把活跃计数转移成不可变批次。该操作和清理动作在 Redis 内一次完成。
     */
    public void snapshotDirtyCounts(int maxBatches) {
        Long pending = redisTemplate.opsForHash().size(CourseCacheKeys.courseViewPendingHash());
        long remaining = maxBatches - (pending == null ? 0 : pending);
        if (remaining <= 0) {
            return;
        }
        Set<String> ids = redisTemplate.opsForSet()
                .distinctRandomMembers(CourseCacheKeys.courseViewDirtySet(), remaining);
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (String courseId : ids) {
            try {
                redisTemplate.execute(
                        SNAPSHOT_SCRIPT,
                        List.of(
                                CourseCacheKeys.courseViewCount(Long.valueOf(courseId)),
                                CourseCacheKeys.courseViewDirtySet(),
                                CourseCacheKeys.courseViewPendingHash()),
                        courseId,
                        UUID.randomUUID().toString());
            } catch (NumberFormatException ex) {
                log.error("课程浏览量脏数据包含非法课程 id，保留在 Redis 等待人工处理，courseId={}", courseId);
            }
        }
    }

    /** 获取当前等待写入 MySQL 的不可变批次。 */
    public Map<Object, Object> pendingBatches(int maxBatches) {
        Map<Object, Object> batches = new LinkedHashMap<>();
        ScanOptions options = ScanOptions.scanOptions().count(maxBatches).build();
        try (Cursor<Map.Entry<Object, Object>> cursor =
                     redisTemplate.opsForHash().scan(CourseCacheKeys.courseViewPendingHash(), options)) {
            while (batches.size() < maxBatches && cursor.hasNext()) {
                Map.Entry<Object, Object> entry = cursor.next();
                batches.put(entry.getKey(), entry.getValue());
            }
        }
        return batches;
    }

    /** 只有数据库事务成功后才确认删除待处理批次。 */
    public void acknowledge(String batchId, String payload) {
        redisTemplate.execute(
                ACK_SCRIPT,
                List.of(CourseCacheKeys.courseViewPendingHash()),
                batchId,
                payload);
    }

    /** 获取定时汇总任务的分布式锁令牌。 */
    public String tryAcquireFlushLock() {
        String token = UUID.randomUUID().toString();
        Boolean acquired = redisTemplate.opsForValue().setIfAbsent(
                CourseCacheKeys.courseViewFlushLock(), token, FLUSH_LOCK_TTL);
        return Boolean.TRUE.equals(acquired) ? token : null;
    }

    /** 只允许持有当前令牌的实例释放锁。 */
    public void releaseFlushLock(String token) {
        if (token == null) {
            return;
        }
        redisTemplate.execute(
                RELEASE_LOCK_SCRIPT,
                List.of(CourseCacheKeys.courseViewFlushLock()),
                token);
    }
}
