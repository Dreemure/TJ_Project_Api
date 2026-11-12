package com.tjxt.tjsearch.Enums;

import lombok.Getter;

/**
 * 课程状态。
 *
 * <p>取值与老项目 {@code com.tianji.search.enums.CourseStatus} 一致：1-待上架，2-已上架，3-下架，4-已完结。
 * 注意 ES 的 {@code course} 文档里<b>没有</b> status 字段（文档由 tj-course 上架时写入 + Canal 同步），
 * 所以搜索侧目前只用它表达"状态语义"，不参与 ES 查询条件 —— 这一点与老项目一致，
 * 老 {@code SearchServiceImpl} 同样没有按 status 过滤。</p>
 */
@Getter
public enum CourseStatus {
    NOT_READY(1, "待上架"),
    ON_THE_MARKET(2, "已上架"),
    NO_LONGER_BE_SOLD(3, "下架"),
    EXPIRED(4, "已完结");
    ;
    int value;
    String desc;

    CourseStatus(int value, String desc) {
        this.value = value;
        this.desc = desc;
    }
}
