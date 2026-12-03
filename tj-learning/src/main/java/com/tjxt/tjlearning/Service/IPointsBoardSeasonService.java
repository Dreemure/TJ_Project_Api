package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjlearning.Entity.PointsBoardSeason;

import java.time.LocalDateTime;

/**
 * <p>
 *  服务类
 * </p>
 */
public interface IPointsBoardSeasonService extends IService<PointsBoardSeason> {

    /**
     * 按时间查询赛季。
     *
     * @param time 传入的时间
     * @return 该计算或查询得到的数值
     */
    Integer querySeasonByTime(LocalDateTime time);
}

