package com.tjxt.tjcourse.Constants;

import java.util.List;

/**
 * 课程服务缓存 key 的统一拼装入入口。
 */
public final class CourseCacheKeys {

    private CourseCacheKeys() {
    }

    /**
     * 生成课程基础信息的读缓存业务 Key。
     *
     * @param courseId 课程ID
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseInfo(Long courseId) {
        return "course:info:" + courseId;
    }

    /**
     * Redis 中的课程累计浏览量，不随课程详情缓存过期。
     *
     * @param courseId 课程ID
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseViewCount(Long courseId) {
        return "course:views:" + courseId;
    }

    /**
     * 有浏览量变化的课程 id 集合。
     *
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseViewDirtySet() {
        return "course:views:dirty";
    }

    /**
     * 已从活跃计数中转出、等待写入 MySQL 的增量。
     *
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseViewPendingHash() {
        return "course:views:pending";
    }

    /**
     * 浏览量定时汇总任务的 Redis 锁。
     *
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseViewFlushLock() {
        return "course:views:flush:lock";
    }

    /**
     * 生成课程目录缓存的业务 Key，并区分是否包含练习。
     *
     * @param courseId 课程ID
     * @param withPractice 是否附带目录中的练习题
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseCatalogue(Long courseId, boolean withPractice) {
        return "course:catalogue:" + courseId + ":" + withPractice;
    }

    /**
     * 生成课程授课教师 ID 列表的缓存业务 Key。
     *
     * @param courseId 课程ID
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseTeacherIds(Long courseId) {
        return "course:teacher-ids:" + courseId;
    }

    /**
     * 生成课程分类统计的缓存业务 Key。
     *
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String categoryCourseCounts() {
        return "course:category:counts";
    }

    /**
     * 生成包含课程的分类 ID 列表的缓存业务 Key。
     *
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String categoryIdsWithCourse() {
        return "course:category:ids-with-course";
    }

    /**
     * 生成课程评价汇总的缓存业务 Key。
     *
     * @param courseId 课程ID
     * @return 尚未追加统一缓存前缀的业务 Key
     */
    public static String courseEvaluationSummary(Long courseId) {
        return "course:evaluation-summary:" + courseId;
    }

    /**
     * 列出指定课程关联的读缓存业务 Key。
     *
     * @param courseId 课程ID
     * @return 符合条件的allof课程列表
     */
    public static List<String> allOfCourse(Long courseId) {
        return List.of(
                courseInfo(courseId),
                courseCatalogue(courseId, true),
                courseCatalogue(courseId, false),
                courseTeacherIds(courseId));
    }

    /**
     * 列出需要同步失效的课程分类统计缓存业务 Key。
     *
     * @return 符合条件的分类aggregates列表
     */
    public static List<String> categoryAggregates() {
        return List.of(categoryCourseCounts(), categoryIdsWithCourse());
    }
}
