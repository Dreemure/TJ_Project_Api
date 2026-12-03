package com.tjxt.tjcourse.Cache;

import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcourse.Constants.CourseCacheKeys;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 课程缓存失效器。
 *
 * <p>抽出来的原因：写侧（命令服务）与兼容入口都要失效同一批缓存，
 * 如果各写一份，哪天缓存键改了就会漏掉一处——这类问题不会报错，只会表现为"数据看起来不对"。</p>
 *
 * <p>只做失效，不负责读取；读侧的缓存由各自服务用 {@link RedisCacheHelper} 自己管。</p>
 */
@Component
public class CourseCacheInvalidator {

    private final RedisCacheHelper cacheHelper;

    /**
     * 初始化课程缓存失效组件所需的依赖与配置。
     *
     * @param cacheHelper 用于访问Redis缓存helper的依赖
     */
    public CourseCacheInvalidator(RedisCacheHelper cacheHelper) {
        this.cacheHelper = cacheHelper;
    }

    /**
     * 课程自身缓存 + 分类聚合缓存，事务提交后失效。
     *
     * @param courseId 课程ID
     */
    public void invalidateCourse(Long courseId) {
        List<String> keys = new ArrayList<>(CourseCacheKeys.allOfCourse(courseId));
        keys.addAll(CourseCacheKeys.categoryAggregates());
        cacheHelper.evictAllAfterCommit(keys);
    }
}
