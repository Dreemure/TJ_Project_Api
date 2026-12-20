package com.tjxt.tjcommon.Autoconfigure.Outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * outbox 事件表访问。
 */
public interface OutboxEventMapper extends BaseMapper<OutboxEvent> {

    /** 按 id 升序读取一批已到期的待发布事件。退避中的事件会等到下一次到期再读。 */
    @Select("""
            SELECT id, aggregate_type, aggregate_id, event_type, payload, status, attempts, next_attempt_at, created_at, updated_at
            FROM outbox_event
            WHERE status = 0
              AND (next_attempt_at IS NULL OR next_attempt_at <= NOW())
            ORDER BY id
            LIMIT #{limit}
            """)
    List<OutboxEvent> selectPending(@Param("limit") int limit);

    /** 统计已到期的待发布条数，用于积压告警。 */
    @Select("""
            SELECT COUNT(*)
            FROM outbox_event
            WHERE status = 0
              AND (next_attempt_at IS NULL OR next_attempt_at <= NOW())
            """)
    long countDue();

    /**
     * 统计准死信条数：待发布且已失败 5 次（{@code OutboxRelay.MAX_ATTEMPTS - 1}），下一次失败即转死信。
     * <p>只按 status 前缀走现有索引 idx_outbox_status_id，不回表扫描全量历史事件。</p>
     */
    @Select("""
            SELECT COUNT(*)
            FROM outbox_event
            WHERE status = 0
              AND attempts >= 5
            """)
    long countPendingRetry();

    /** 标记已发布；并发下只有一个 relay 能命中 status = 0 的行。 */
    @Update("UPDATE outbox_event SET status = 1, next_attempt_at = NULL, updated_at = NOW() WHERE id = #{id} AND status = 0")
    int markPublished(@Param("id") Long id);

    /** 发布失败：重试次数 + 1，并写入下次可投递时间（指数退避）。 */
    @Update("""
            UPDATE outbox_event
            SET attempts = attempts + 1, next_attempt_at = #{nextAttemptAt}, updated_at = NOW()
            WHERE id = #{id} AND status = 0
            """)
    int markFailed(@Param("id") Long id, @Param("nextAttemptAt") LocalDateTime nextAttemptAt);

    /**
     * 原表标记为死信：status = 2，attempts 与死信记录保持同一次计数。
     * <p>先 {@link #insertDeadLetter} 后本方法，保证任何时刻事件都不会凭空消失。</p>
     */
    @Update("UPDATE outbox_event SET status = 2, attempts = attempts + 1, updated_at = NOW() WHERE id = #{id} AND status = 0")
    int markDead(@Param("id") Long id);

    /**
     * 把重试耗尽的事件复制到死信表：trade_no 取原表 aggregate_id。
     * <p>用 INSERT IGNORE 保证重复执行幂等（死信表主键即原事件 id）。</p>
     */
    @Insert("""
            INSERT IGNORE INTO outbox_dead_letter (id, trade_no, event_type, payload, attempts, reason, failed_at)
            SELECT id, aggregate_id, event_type, payload, attempts + 1, #{reason}, NOW()
            FROM outbox_event
            WHERE id = #{id} AND status = 0
            """)
    int insertDeadLetter(@Param("id") Long id, @Param("reason") String reason);
}
