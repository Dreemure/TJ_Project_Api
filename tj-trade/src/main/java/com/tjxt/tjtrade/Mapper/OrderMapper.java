package com.tjxt.tjtrade.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjtrade.Entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * <p>
 * 订单 Mapper 接口
 * </p>
 *
 * <p>{@code getById} 是老项目自定义的一条查询（XML 实现在
 * {@code resources/mapper/OrderMapper.xml}）：它<b>不</b>经过逻辑删除拦截，
 * 因为老项目退款/详情链路要能按 id 拿到订单原始行。
 * 注意它与 {@code IService#getById} 同名但不是一回事（后者走 BaseMapper.selectById，会自动过滤 deleted）。</p>
 */
@Mapper
public interface OrderMapper extends BaseMapper<Order> {

    /**
     * 按主键查询订单（自定义 SQL，不附加逻辑删除条件）。
     *
     * @param id 订单id
     * @return 订单；不存在返回 null
     */
    Order getById(@Param("id") Long id);
}
