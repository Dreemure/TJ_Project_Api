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
    /**
     * 统计指定用户在时间段内的积分，结束时间不包含在内。
     *
     * @param userId 用户 ID
     * @param begin 传入的起始
     * @param end 查询时间范围的结束时间
     * @return 该计算或查询得到的数值
     */
    int queryPoints(Long userId, LocalDateTime begin, LocalDateTime end);

    /**
     * 记录指定类型的积分变动。
     *
     * @param userId 用户 ID
     * @param points 传入的积分
     * @param type 传入的类型
     */
    void addPointsRecord(Long userId, int points, PointsRecordType type);

    /**
     * 查询当前用户当天获得的积分。
     *
     * @return 积分statistics列表
     */
    List<PointsStatisticsVO> queryMyPointsToday();

}
