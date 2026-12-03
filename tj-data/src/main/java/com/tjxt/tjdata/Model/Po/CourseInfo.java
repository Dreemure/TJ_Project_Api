package com.tjxt.tjdata.Model.Po;

import lombok.Data;

import java.io.Serializable;

/**
 * 承载课程信息处理过程中的数据与约定。
 */
@Data
public class CourseInfo implements Serializable {

    private String category;
    private String name;
    private Integer newStuNum;
    private Double orderAmount;

}

