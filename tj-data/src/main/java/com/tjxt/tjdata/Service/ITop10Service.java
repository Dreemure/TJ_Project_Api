package com.tjxt.tjdata.Service;

import com.tjxt.tjdata.Model.Dto.Top10DataSetDTO;
import com.tjxt.tjdata.Model.Vo.Top10DataVO;

/**
 * 定义前十业务的服务契约。
 */
public interface ITop10Service {

    /**
     * 获取top数据
     *
     * @return 按新增学员数和订单金额分别排列的课程前十榜单
     */
    Top10DataVO getTop10Data();

    /**
     * top 10数据设置
     * @param top10DataSetDTO 快照版本和参与排行的课程数据
     */
    void setTop10Data(Top10DataSetDTO top10DataSetDTO);

}
