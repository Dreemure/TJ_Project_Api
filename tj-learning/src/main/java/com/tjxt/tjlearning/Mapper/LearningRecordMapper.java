package com.tjxt.tjlearning.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjlearning.Entity.LearningRecord;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * <p>
 * 学习记录表 Mapper 接口
 * </p>
 */
public interface LearningRecordMapper extends BaseMapper<LearningRecord> {

    /**
     * 统计已学过的课程小节数。
     *
     * @param userId 用户 ID
     * @param begin 传入的起始
     * @param end 查询时间范围的结束时间
     * @return ID与num列表
     */
    @Select("""
            SELECT lesson_id AS id, COUNT(*) AS num
            FROM learning_record
            WHERE user_id = #{userId} AND finished = 1 AND lesson_id IS NOT NULL
              AND finish_time >= #{begin} AND finish_time < #{end}
            GROUP BY lesson_id
            """)
    List<IdAndNumDTO> countLearnedSections(
            @Param("userId") Long userId,
            @Param("begin") LocalDateTime begin,
            @Param("end") LocalDateTime end);
}

