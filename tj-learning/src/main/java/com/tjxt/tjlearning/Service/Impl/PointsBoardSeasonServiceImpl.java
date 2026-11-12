package com.tjxt.tjlearning.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjlearning.Entity.PointsBoardSeason;
import com.tjxt.tjlearning.Mapper.PointsBoardSeasonMapper;
import com.tjxt.tjlearning.Service.IPointsBoardSeasonService;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * <p>
 *  服务实现类
 * </p>
 */
@Service
public class PointsBoardSeasonServiceImpl extends ServiceImpl<PointsBoardSeasonMapper, PointsBoardSeason> implements IPointsBoardSeasonService {

    @Override
    public Integer querySeasonByTime(LocalDateTime time) {
        Optional<PointsBoardSeason> optional = lambdaQuery()
                .le(PointsBoardSeason::getBeginTime, time)
                .ge(PointsBoardSeason::getEndTime, time)
                .oneOpt();
        return optional.map(PointsBoardSeason::getId).orElse(null);
    }
}
