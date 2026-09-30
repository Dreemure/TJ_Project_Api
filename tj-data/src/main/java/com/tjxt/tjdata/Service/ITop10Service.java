package com.tjxt.tjdata.Service;

import com.tjxt.tjdata.Model.Dto.Top10DataSetDTO;
import com.tjxt.tjdata.Model.Vo.Top10DataVO;

public interface ITop10Service {

    /**
     * 获取top数据
     *
     * @return
     */
    Top10DataVO getTop10Data();

    /**
     * top 10数据设置
     * @param top10DataSetDTO
     */
    void setTop10Data(Top10DataSetDTO top10DataSetDTO);

}
