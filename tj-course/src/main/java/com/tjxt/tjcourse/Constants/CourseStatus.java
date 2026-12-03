package com.tjxt.tjcourse.Constants;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.Objects;

/**
 * 定义课程状态及其展示说明。
 */
@Getter
@AllArgsConstructor
public enum CourseStatus {

    NO_UP_SHELF(1, "待上架"),
    SHELF(2, "已上架"),
    DOWN_SHELF(3, "下架"),
    FINISHED(4, "已完结");
    private final Integer status;
    private final String desc;

    /**
     * 读取课程状态的展示说明。
     *
     * @param status 目标或查询状态
     * @return 生成或查询得到的降序文本
     */
    public static String desc(Integer status) {
        for (CourseStatus courseStatus : values()) {
            if (Objects.equals(courseStatus.getStatus(), status)) {
                return courseStatus.getDesc();
            }
        }
        return null;
    }

    /**
     * 判断给定值是否匹配当前课程状态。
     *
     * @param status 目标或查询状态
     * @return 本次条件判断的结果
     */
    public boolean equals(Integer status){
        return this.status.intValue() == status;
    }

}
