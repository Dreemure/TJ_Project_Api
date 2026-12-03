package com.tjxt.tjdata.Model.Vo;


import lombok.Data;

import java.util.List;

/**
 * 封装接口返回的ECharts数据。
 */
@Data
public class EchartsVO {
    private List<AxisVO> xAxis;
    private List<AxisVO> yAxis;
    private List<SerierVO> series;
}

