package com.tjxt.tjcourse.Model.Query;

import lombok.Data;

/** 草稿课程分类统计查询行。 */
@Data
public class CourseCategoryCountRow {

    private Long categoryId;
    private Integer courseCount;
}
