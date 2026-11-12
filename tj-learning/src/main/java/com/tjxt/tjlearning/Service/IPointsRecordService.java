package com.tjxt.tjlearning.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjlearning.Entity.PointsRecord;
import com.tjxt.tjlearning.Enums.PointsRecordType;
import com.tjxt.tjlearning.Model.Vo.PointsStatisticsVO;

import java.util.List;
import java.time.LocalDateTime;

/**
 * <p>
 * 学习积分记录，每个月底清零 服务类
 * </p>
 */
public interface IPointsRecordService extends IService<PointsRecord> {
    /** 统计指定用户在时间段内的积分，结束时间不包含在内。 */
    int queryPoints(Long userId, LocalDateTime begin, LocalDateTime end);

    void addPointsRecord(Long userId, int points, PointsRecordType type);

    List<PointsStatisticsVO> queryMyPointsToday();

}
