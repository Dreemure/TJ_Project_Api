package com.tjxt.payservice.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.payservice.Entity.RefundOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 退款订单 Mapper 接口
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.mapper.RefundOrderMapper}。老项目里
 * {@code resources/mapper/TradeClient.xml} 的 namespace <b>写的就是 RefundOrderMapper</b>
 * （文件名与内容不一致，是个历史笔误），内容为空、没有自定义 SQL，
 * 所以这里只保留 Mapper 接口 + 一个说明性的 XML，
 * <b>不再沿用 {@code TradeClient.xml} 这个误导性文件名</b>。</p>
 */
@Mapper
public interface RefundOrderMapper extends BaseMapper<RefundOrder> {
}
