package com.tjxt.payservice.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.payservice.Entity.PayChannel;
import org.apache.ibatis.annotations.Mapper;

/**
 * 支付渠道 Mapper，使用 MyBatis-Plus 基础查询，无对应 XML。
 */
@Mapper
public interface PayChannelMapper extends BaseMapper<PayChannel> {
}
