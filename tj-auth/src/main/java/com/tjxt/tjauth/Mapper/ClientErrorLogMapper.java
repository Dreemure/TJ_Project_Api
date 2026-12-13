package com.tjxt.tjauth.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjauth.Entity.ClientErrorLog;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;

/**
 * 前端错误日志 Mapper。
 */
@Mapper
public interface ClientErrorLogMapper extends BaseMapper<ClientErrorLog> {

    /**
     * 分批删除指定时间之前的日志。
     *
     * @param threshold 截止时间（不含）
     * @param limit     单批最多删除条数
     * @return 实际删除条数
     */
    @Delete("DELETE FROM client_error_log WHERE created_at < #{threshold} LIMIT #{limit}")
    int deleteBefore(@Param("threshold") LocalDateTime threshold, @Param("limit") int limit);

    /**
     * 统计表总行数，用于表规模指标。
     *
     * @return 当前行数
     */
    @Select("SELECT COUNT(*) FROM client_error_log")
    long countAll();
}
