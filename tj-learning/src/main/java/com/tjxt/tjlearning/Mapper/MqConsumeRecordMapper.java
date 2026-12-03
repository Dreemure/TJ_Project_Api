package com.tjxt.tjlearning.Mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 学习服务消息去重记录 Mapper。 */
@Mapper
public interface MqConsumeRecordMapper {

    /**
     * 抢占事件处理权。唯一键冲突代表同一事件已经成功进入过事务。
     * @param consumerGroup 传入的消费者group
     * @param eventId 事件标识，用于识别同一事件
     * @param eventType 传入的事件类型
     * @return 该计算或查询得到的数值
     */
    @Insert("INSERT IGNORE INTO mq_consume_record "
            + "(consumer_group, event_id, event_type, create_time) "
            + "VALUES (#{consumerGroup}, #{eventId}, #{eventType}, CURRENT_TIMESTAMP)")
    int tryClaim(@Param("consumerGroup") String consumerGroup,
                 @Param("eventId") String eventId,
                 @Param("eventType") String eventType);
}
