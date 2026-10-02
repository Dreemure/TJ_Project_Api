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

    Integer querySeasonByTime(LocalDateTime time);
}

