package com.tjxt.tjtrade.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjtrade.Entity.Order;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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

    /**
     * 下单幂等回放：按 (user_id, request_id) 查订单。自定义 SQL 不附加逻辑删除条件——
     * 同一个请求号永远对应同一张订单（即使已被逻辑删除，也返回原单，而不是重新落库）。
     *
     * @param userId    用户 id
     * @param requestId 客户端下单请求号
     * @return 订单；不存在返回 null
     */
    @Select("SELECT * FROM `order` WHERE user_id = #{userId} AND request_id = #{requestId} LIMIT 1")
    Order selectByRequestId(@Param("userId") Long userId, @Param("requestId") String requestId);

    /**
     * 同 {@link #selectByRequestId}，但用锁定读（FOR UPDATE）取最新已提交的行。
     * <p>并发重复提交撞唯一键后，当前事务的可重复读快照看不到对方刚提交的订单，必须用当前读。</p>
     */
    @Select("SELECT * FROM `order` WHERE user_id = #{userId} AND request_id = #{requestId} LIMIT 1 FOR UPDATE")
    Order selectByRequestIdForUpdate(@Param("userId") Long userId, @Param("requestId") String requestId);

    /**
     * 同 {@link #selectByRequestIdForUpdate}，按订单 id 当前读（并发重复提交的退路，orderId 也当幂等键用）。
     */
    @Select("SELECT * FROM `order` WHERE id = #{id} FOR UPDATE")
    Order selectByIdForUpdate(@Param("id") Long id);
}
