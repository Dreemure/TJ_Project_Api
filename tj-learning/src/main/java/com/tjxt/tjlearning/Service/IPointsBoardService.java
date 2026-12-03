package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjlearning.Entity.PointsBoard;
import com.tjxt.tjlearning.Model.Query.PointsBoardQuery;
import com.tjxt.tjlearning.Model.Vo.PointsBoardVO;

import java.util.List;

/**
 * <p>
 * 学霸天梯榜 服务类
 * </p>
 */
public interface IPointsBoardService extends IService<PointsBoard> {
    /**
     * 按赛季查询积分榜单。
     *
     * @param query 本次查询使用的筛选条件
     * @return 积分榜单
     */
    PointsBoardVO queryPointsBoardBySeason(PointsBoardQuery query);

    /**
     * 按赛季创建用于存放积分榜结果的表。
     *
     * @param season 传入的赛季
     */
    void createPointsBoardTableBySeason(Integer season);

    /**
     * 查询当前榜单列表。
     *
     * @param key 用于定位记录的键
     * @param pageNo 要查询的页码
     * @param pageSize 每页最大记录数
     * @return 积分榜单列表
     */
    List<PointsBoard> queryCurrentBoardList(String key, Integer pageNo, Integer pageSize);
}

