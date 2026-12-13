package com.tjxt.tjcommon.Autoconfigure.Outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 已消费事件标记表访问。
 */
public interface ProcessedEventMapper extends BaseMapper<ProcessedEvent> {

    /**
     * 删除 processed_at 早于 cutoff 的记录，单次最多 limit 条（分批清理用）。
     *
     * @param cutoff 截止时间（不含）
     * @param limit  单批上限
     * @return 实际删除条数
     */
    @Delete("DELETE FROM processed_event WHERE processed_at < #{cutoff} LIMIT #{limit}")
    int deleteBefore(@Param("cutoff") LocalDateTime cutoff, @Param("limit") int limit);
}
