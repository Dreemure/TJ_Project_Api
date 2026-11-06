package com.tjxt.tjcourse.Utils;

import com.tjxt.tjcourse.Constants.CourseCacheKeys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 课程浏览量计数器。
 *
 * <p>浏览量是高频写入，先写 Redis 计数，避免每次打开详情都更新 MySQL。
 * Lua 让「自增」在 Redis 内完成，后续如果增加去重或采样规则，也能继续放在同一个原子操作里。</p>
 */
@Slf4j
@Component
public class CourseViewCounter {

    private static final DefaultRedisScript<Long> INCREMENT_SCRIPT = new DefaultRedisScript<>(
            "return redis.call('INCRBY', KEYS[1], 1)",
            Long.class);

    private final StringRedisTemplate redisTemplate;

    public CourseViewCounter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 增加一次课程浏览量。
     *
     * @param courseId 课程 id
     * @return 增加后的总浏览量；Redis 暂时不可用时返回 0，不影响详情接口
     */
    public long increment(Long courseId) {
        if (courseId == null) {
            return 0L;
        }
        try {
            Long value = redisTemplate.execute(
                    INCREMENT_SCRIPT,
                    List.of(CourseCacheKeys.courseViewCount(courseId)));
            return value == null ? 0L : value;
        } catch (RuntimeException ex) {
            log.warn("课程浏览量写入 Redis 失败，courseId={}", courseId, ex);
            return 0L;
        }
    }
}
