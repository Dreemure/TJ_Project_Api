package com.tjxt.tjdata.Service;

import com.tjxt.tjdata.Model.Dto.TodayDataDTO;
import com.tjxt.tjdata.Model.Vo.TodayDataVO;

public interface ITodayDataService {

    /**
     * 获取今日数据
     * @return
     */
    TodayDataVO get();

    /**
     * 设置今日数据
     * @param todayDataDTO
     */
    void set(TodayDataDTO todayDataDTO);
}
