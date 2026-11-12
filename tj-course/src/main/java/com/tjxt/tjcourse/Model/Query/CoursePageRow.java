package com.tjxt.tjcourse.Model.Query;

import lombok.Data;

import java.time.LocalDateTime;

/** 课程列表查询行，由专用 QueryMapper 直接映射。 */
@Data
public class CoursePageRow {

    private Long id;
    private Integer version;
    private String name;
    private Long price;
    private String coverUrl;
    private String categories;
    private Integer sections;
    private Integer score;
    private Integer status;
    private Long updater;
    private LocalDateTime updateTime;
    private Integer step;
    private LocalDateTime publishTime;
    private LocalDateTime purchaseEndTime;
}
