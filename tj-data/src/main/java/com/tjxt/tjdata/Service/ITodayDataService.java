package com.tjxt.tjdata.Service;

import com.tjxt.tjdata.Model.Dto.TodayDataDTO;
import com.tjxt.tjdata.Model.Vo.TodayDataVO;

/**
 * 定义今日数据业务的服务契约。
 */
public interface ITodayDataService {

    /**
     * 获取今日数据
     * @return 当天订单、访问、学员等指标，快照缺项时通过汇总结果补齐
     */
    TodayDataVO get();

    /**
     * 设置今日数据
     * @param todayDataDTO 快照版本和待写入的当天经营指标
     */
    void set(TodayDataDTO todayDataDTO);
}
