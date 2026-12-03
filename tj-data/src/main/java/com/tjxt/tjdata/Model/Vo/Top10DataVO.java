package com.tjxt.tjdata.Model.Vo;

import com.tjxt.tjdata.Model.Po.CourseInfo;
import lombok.Data;

import java.util.List;

/**
 * 封装接口返回的前十数据数据。
 */
@Data
public class Top10DataVO {

    // 热门课程
    private List<CourseInfo> hot;

    // 热销课程
    private List<CourseInfo> hotSales;

}

