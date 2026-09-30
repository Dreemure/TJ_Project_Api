package com.tjxt.tjdata.Service;

import com.tjxt.tjdata.Model.Dto.BoardDataSetDTO;
import com.tjxt.tjdata.Model.Vo.EchartsVO;

import java.util.List;

public interface IBoardService {

    /**
     * 看板数据获取
     *
     * @param types 数据类型
     * @return
     */
    EchartsVO boardData(List<Integer> types);

    /**
     * 设置看板数据
     *
     * @param boardDataSetDTO
     */
    void setBoardData(BoardDataSetDTO boardDataSetDTO);
}