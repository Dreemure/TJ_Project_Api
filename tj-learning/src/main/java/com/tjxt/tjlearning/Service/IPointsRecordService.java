package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjlearning.Entity.PointsRecord;
import com.tjxt.tjlearning.Enums.PointsRecordType;
import com.tjxt.tjlearning.Model.Vo.PointsStatisticsVO;

import java.util.List;

/**
 * <p>
 * 学习积分记录，每个月底清零 服务类
 * </p>
 */
public interface IPointsRecordService extends IService<PointsRecord> {
    void addPointsRecord(Long userId, int points, PointsRecordType type);

    List<PointsStatisticsVO> queryMyPointsToday();

}
