package com.tjxt.tjcommon.Autoconfigure.Outbox;

import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 已消费事件标记：eventId 唯一，消费端先插入成功再处理，重复投递直接跳过。
 * <p>表 processed_event 由各消费方业务库自建（见 db/migrations/006_outbox.sql）。</p>
 */
@Data
@TableName("processed_event")
public class ProcessedEvent {

    /** 事件唯一 id（outbox_event.id 的字符串形式） */
    @TableId
    private String eventId;

    private LocalDateTime processedAt;
}
