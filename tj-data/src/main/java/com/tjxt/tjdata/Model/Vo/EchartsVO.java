package com.tjxt.tjdata.Model.Vo;


import lombok.Data;

import java.util.List;

@Data
public class EchartsVO {
    private List<AxisVO> xAxis;
    private List<AxisVO> yAxis;
    private List<SerierVO> series;
}

