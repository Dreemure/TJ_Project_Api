package com.tjxt.tjdata.Model.Vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 封装接口返回的图表序列数据。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class SerierVO {

    //折线图
    public static final String TYPE_LINE = "line";
    //柱状图
    public static final String TYPE_BAR = "bar";
    //饼图
    public static final String TYPE_PIE = "pie";

    private String name;
    private String type;
    private List<?> data;
    private String max;
    private String min;


}
