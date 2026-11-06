package com.tjxt.tjcourse.Constants;

import java.util.List;

/**
 * 课程服务缓存 key 的统一拼装入入口。
 */
public final class CourseCacheKeys {

    private CourseCacheKeys() {
    }

    public static String courseInfo(Long courseId) {
        return "course:info:" + courseId;
    }

    /** Redis 中的课程累计浏览量，不随课程详情缓存过期。 */
    public static String courseViewCount(Long courseId) {
        return "course:views:" + courseId;
    }

    public static String courseCatalogue(Long courseId, boolean withPractice) {
        return "course:catalogue:" + courseId + ":" + withPractice;
    }

    public static String courseTeacherIds(Long courseId) {
        return "course:teacher-ids:" + courseId;
    }

    public static String categoryCourseCounts() {
        return "course:category:counts";
    }

    public static String categoryIdsWithCourse() {
        return "course:category:ids-with-course";
    }

    public static String courseEvaluationSummary(Long courseId) {
        return "course:evaluation-summary:" + courseId;
    }

    public static List<String> allOfCourse(Long courseId) {
        return List.of(
                courseInfo(courseId),
                courseCatalogue(courseId, true),
                courseCatalogue(courseId, false),
                courseTeacherIds(courseId));
    }

    public static List<String> categoryAggregates() {
        return List.of(categoryCourseCounts(), categoryIdsWithCourse());
    }
}
