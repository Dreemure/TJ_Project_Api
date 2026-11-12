package com.tjxt.payservice.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.payservice.Entity.PayOrder;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 支付订单 Mapper 接口
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.mapper.PayOrderMapper}。老项目的
 * {@code resources/mapper/PayOrderMapper.xml} 同样只有空的 {@code <mapper>} 标签，
 * 没有任何自定义 SQL（老代码的分页/条件更新全部由 MyBatis-Plus 的
 * {@code lambdaQuery/lambdaUpdate} 生成），因此无需移植 SQL。</p>
 */
@Mapper
public interface PayOrderMapper extends BaseMapper<PayOrder> {
}
