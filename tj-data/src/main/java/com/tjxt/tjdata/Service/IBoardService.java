package com.tjxt.tjdata.Service;

import com.tjxt.tjdata.Model.Dto.BoardDataSetDTO;
import com.tjxt.tjdata.Model.Vo.EchartsVO;

import java.util.List;

/**
 * 定义榜单业务的服务契约。
 */
public interface IBoardService {

    /**
     * 看板数据获取
     *
     * @param types 数据类型
     * @return 包含日期轴、指标轴及对应数据序列的经营图表数据
     */
    EchartsVO boardData(List<Integer> types);

    /**
     * 设置看板数据
     *
     * @param boardDataSetDTO 快照版本、指标类型及对应数据序列
     */
    void setBoardData(BoardDataSetDTO boardDataSetDTO);
}