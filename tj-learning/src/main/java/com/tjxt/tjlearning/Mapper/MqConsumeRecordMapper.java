package com.tjxt.tjlearning.Mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 学习服务消息去重记录 Mapper。 */
@Mapper
public interface MqConsumeRecordMapper {

    /**
     * 抢占事件处理权。唯一键冲突代表同一事件已经成功进入过事务。
     */
    @Insert("INSERT IGNORE INTO mq_consume_record "
            + "(consumer_group, event_id, event_type, create_time) "
            + "VALUES (#{consumerGroup}, #{eventId}, #{eventType}, CURRENT_TIMESTAMP)")
    int tryClaim(@Param("consumerGroup") String consumerGroup,
                 @Param("eventId") String eventId,
                 @Param("eventType") String eventType);
}
