package com.tjxt.tjlearning.Entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 学习服务已处理的 RabbitMQ 事件，用唯一键保证重复投递只落一次。 */
@Data
@TableName("mq_consume_record")
public class MqConsumeRecord {

    private String consumerGroup;
    private String eventId;
    private String eventType;
    private LocalDateTime createTime;
}
