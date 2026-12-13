package com.tjxt.tjcommon.Autoconfigure.Outbox;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * outbox 事件：与业务写入同事务落库，由 {@link OutboxRelay} 异步发布到 MQ。
 * <p>表 outbox_event 由各业务库自建（见 db/migrations/006_outbox.sql、007_outbox_retry.sql）。</p>
 */
@Data
@TableName("outbox_event")
public class OutboxEvent {

    /** 主键（雪花） */
    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /** 聚合类型，如 order / payment / coupon / user */
    private String aggregateType;

    /** 聚合 id（字符串，兼容雪花与业务编号） */
    private String aggregateId;

    /** 事件类型，同时作为 RabbitMQ routing key */
    private String eventType;

    /** 事件负载（JSON） */
    private String payload;

    /** 0 待发布，1 已发布，2 已转死信 */
    private Integer status;

    /** 发布失败次数（重试计数） */
    private Integer attempts;

    /** 下次可投递时间；为空表示立即可投递（新事件） */
    private LocalDateTime nextAttemptAt;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
