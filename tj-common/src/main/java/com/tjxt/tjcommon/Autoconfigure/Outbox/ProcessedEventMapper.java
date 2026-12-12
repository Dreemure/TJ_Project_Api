package com.tjxt.tjcommon.Autoconfigure.Outbox;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 已消费事件标记表访问。
 */
public interface ProcessedEventMapper extends BaseMapper<ProcessedEvent> {
}
