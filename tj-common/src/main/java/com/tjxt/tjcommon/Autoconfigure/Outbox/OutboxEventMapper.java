package com.tjxt.tjcommon.Autoconfigure.Outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * outbox 事件表访问。
 */
public interface OutboxEventMapper extends BaseMapper<OutboxEvent> {

    /** 取一批待发布事件（按 id 升序，保证同一聚合的先后顺序）。 */
    @Select("""
            SELECT id, aggregate_type, aggregate_id, event_type, payload, status, retry_count, created_at, updated_at
            FROM outbox_event
            WHERE status = 0
            ORDER BY id
            LIMIT #{limit}
            """)
    List<OutboxEvent> selectPending(@Param("limit") int limit);

    /** 标记已发布；并发下只有一个 relay 能命中 status = 0 的行。 */
    @Update("UPDATE outbox_event SET status = 1, updated_at = NOW() WHERE id = #{id} AND status = 0")
    int markPublished(@Param("id") Long id);

    /** 发布失败：重试次数 + 1，下次轮询继续尝试。 */
    @Update("UPDATE outbox_event SET retry_count = retry_count + 1, updated_at = NOW() WHERE id = #{id}")
    int markFailed(@Param("id") Long id);
}
