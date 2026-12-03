package com.tjxt.tjdata.Model.Vo;

import com.tjxt.tjcommon.Utils.DateUtils;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 封装接口返回的坐标轴数据。
 */
@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class AxisVO {

    //数值轴
    public static final String TYPE_VALUE = "value";
    //类目轴
    public static final String TYPE_CATEGORY = "category";
    //时间轴
    public static final String TYPE_TIME = "time";
    //对数轴
    public static final String TYPE_LOG = "log";

    private String type;
    //最大值 带单位
    private Double max;
    //最小值 带单位
    private Double min;
    //平均值不带单位
    private Double average;
    // 数据
    private List<?> data;
    //interval
    private Double interval;


    /**
     * 构造最近十五天的图表坐标轴。
     *
     * @return 坐标轴
     */
    public static AxisVO last15Day() {

        return new AxisVO(
                TYPE_CATEGORY,
                null,
                null,
                null,
                DateUtils.last15Day(),
                null
        );
    }

}

