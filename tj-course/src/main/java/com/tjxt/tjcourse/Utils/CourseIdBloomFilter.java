package com.tjxt.tjcourse.Utils;

import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.Collections;

/**
 * 课程 ID 的布隆过滤器。
 *
 * <p>雪花 ID 只作为输入参与哈希，不直接作为 Redis Bitmap 的 offset，
 * 因此不会因为 ID 数值较大而分配巨大的位图。过滤器只用于提前判断，
 * 判断为不存在时可以直接结束请求，判断为存在时仍然要查询缓存或数据库。</p>
 */
@Component
@Slf4j
public class CourseIdBloomFilter {

    private static final String KEY = "tj:bloom:course:id:v1";
    private static final String READY_KEY = KEY + ":ready";
    private static final int BIT_SIZE = 1 << 22;
    private static final int HASH_COUNT = 6;
    private static final long SECOND_HASH_SEED = 0x9E3779B97F4A7C15L;

    private static final DefaultRedisScript<Long> CONTAINS_SCRIPT = new DefaultRedisScript<>("""
            for i = 1, #ARGV do
                if redis.call('GETBIT', KEYS[1], ARGV[i]) == 0 then
                    return 0
                end
            end
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> ADD_SCRIPT = new DefaultRedisScript<>("""
            local changed = 0
            for i = 1, #ARGV do
                if redis.call('SETBIT', KEYS[1], ARGV[i], 1) == 0 then
                    changed = 1
                end
            end
            return changed
            """, Long.class);

    private final StringRedisTemplate redisTemplate;

    /**
     * 初始化课程ID布隆过滤器所需的依赖与配置。
     *
     * @param redisTemplate 用于访问stringRedis的依赖
     */
    public CourseIdBloomFilter(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 判断课程 ID 是否可能存在。Redis 故障时返回 true，让请求继续回源，避免缓存组件影响主流程。
     * @param courseId 课程ID
     * @return 本次条件判断的结果
     */
    public boolean mightContain(Long courseId) {
        if (courseId == null || courseId <= 0) {
            return false;
        }
        try {
            // 首次启动会先从数据库重建过滤器。重建完成前放行，避免把尚未写入过滤器的真实课程误判为不存在。
            if (!Boolean.TRUE.equals(redisTemplate.hasKey(READY_KEY))) {
                return true;
            }
            Long result = redisTemplate.execute(
                    CONTAINS_SCRIPT,
                    Collections.singletonList(KEY),
                    offsets(courseId));
            return Long.valueOf(1L).equals(result);
        } catch (RuntimeException ex) {
            log.debug("课程 ID 布隆过滤器读取失败，继续回源查询，courseId={}", courseId, ex);
            return true;
        }
    }

    /**
     * 将已确认存在的课程 ID 写入过滤器。布隆过滤器不支持删除，课程下架或逻辑删除不会影响正确性。
     * @param courseId 课程ID
     */
    public void add(Long courseId) {
        if (courseId == null || courseId <= 0) {
            return;
        }
        try {
            redisTemplate.execute(ADD_SCRIPT, Collections.singletonList(KEY), offsets(courseId));
        } catch (RuntimeException ex) {
            log.debug("课程 ID 布隆过滤器写入失败，courseId={}", courseId, ex);
        }
    }

    /**
     * 判断过滤器是否已经完成一次全量初始化。
     * @return 满足该校验条件时为 {@code true}
     */
    public boolean isReady() {
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(READY_KEY));
        } catch (RuntimeException ex) {
            log.debug("课程 ID 布隆过滤器状态读取失败", ex);
            return false;
        }
    }

    /**
     * 标记全量初始化完成。
     */
    public void markReady() {
        try {
            redisTemplate.opsForValue().set(READY_KEY, "1");
        } catch (RuntimeException ex) {
            log.debug("课程 ID 布隆过滤器状态写入失败", ex);
        }
    }

    private String[] offsets(long value) {
        long first = mix64(value);
        long second = mix64(value ^ SECOND_HASH_SEED) | 1L;
        String[] offsets = new String[HASH_COUNT];
        for (int i = 0; i < HASH_COUNT; i++) {
            long hash = first + (long) i * second;
            offsets[i] = Integer.toString((int) Math.floorMod(hash, BIT_SIZE));
        }
        return offsets;
    }

    private long mix64(long value) {
        value = (value ^ (value >>> 30)) * 0xBF58476D1CE4E5B9L;
        value = (value ^ (value >>> 27)) * 0x94D049BB133111EBL;
        return value ^ (value >>> 31);
    }
}
