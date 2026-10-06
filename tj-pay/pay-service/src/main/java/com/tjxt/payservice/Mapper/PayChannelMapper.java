package com.tjxt.payservice.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.payservice.Entity.PayChannel;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 支付渠道 Mapper 接口
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.mapper.PayChannelMapper}，只有单表增删改查，
 * 全部由 {@link BaseMapper} 提供。<b>老项目的 {@code resources/mapper/PayChannelMapper.xml}
 * 是空壳（没有任何自定义 SQL）</b>，所以这里没有需要移植的 SQL；
 * 对应的 XML 只保留 {@code BaseResultMap} 做列-属性映射的显式说明
 * （与 tj-user 的 {@code UserMapper.xml} 写法一致）。</p>
 *
 * <p>标注 {@code @Mapper}：配合启动类上的
 * {@code @MapperScan("com.tjxt.payservice.Mapper")} 双重保证注册，
 * 避免自动扫描在"扫全部接口"的策略下把 Service 接口也注册成 Mapper（见启动类注释）。</p>
 */
@Mapper
public interface PayChannelMapper extends BaseMapper<PayChannel> {
}
