package com.tjxt.tjtrade.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Enums.OrderCancelReason;
import com.tjxt.tjtrade.Model.Dto.PlaceOrderDTO;
import com.tjxt.tjtrade.Model.Query.OrderPageQuery;
import com.tjxt.tjtrade.Model.Vo.OrderConfirmVO;
import com.tjxt.tjtrade.Model.Vo.OrderPageVO;
import com.tjxt.tjtrade.Model.Vo.OrderVO;
import com.tjxt.tjtrade.Model.Vo.PlaceOrderResultVO;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * <p>
 * 订单 服务类
 * </p>
 */
public interface IOrderService extends IService<Order> {

    /**
     * 下单：校验课程可售 → 计算优惠 → 写订单与明细 → 清购物车 → 核销券
     *
     * @param placeOrderDTO 调用方传入的place订单数据
     * @return place订单结果
     */
    PlaceOrderResultVO placeOrder(PlaceOrderDTO placeOrderDTO);

    /**
     * 保存订单与订单明细（同一事务，明细为空/失败即整单回滚）
     *
     * @param order 传入的订单
     * @param orderDetails 传入的订单details
     */
    @Transactional
    void saveOrderAndDetails(Order order, List<OrderDetail> orderDetails);

    /**
     * 取消订单（仅待支付可取消，幂等）
     *
     * @param orderId 订单 ID
     * @param cancelReason 传入的取消reason
     */
    void cancelOrder(Long orderId, OrderCancelReason cancelReason);

    /**
     * 删除订单（逻辑删除，限本人）
     *
     * @param id 订单 ID
     */
    void deleteOrder(Long id);

    /**
     * 分页查询我的订单
     *
     * @param pageQuery 分页和筛选条件
     * @return 订单分页结果
     */
    PageDTO<OrderPageVO> queryMyOrderPage(OrderPageQuery pageQuery);

    /**
     * 按id查询订单详情（含明细与进度节点）
     *
     * @param id 订单 ID
     * @return 订单
     */
    OrderVO queryOrderById(Long id);

    /**
     * 查询订单支付状态与超时时间
     *
     * @param orderId 订单 ID
     * @return place订单结果
     */
    PlaceOrderResultVO queryOrderStatus(Long orderId);

    /**
     * 支付成功回调：改订单/明细状态并发"报名成功"MQ（幂等由状态判断保证）
     *
     * @param payResult 调用方传入的支付结果数据
     */
    void handlePaySuccess(PayResultDTO payResult);

    /**
     * 免费课立即报名：建 0 元订单并直接置为已报名，同时发"报名成功"MQ
     *
     * @param courseId 课程 ID
     * @return place订单结果
     */
    PlaceOrderResultVO enrolledFreeCourse(Long courseId);

    /**
     * 预下单：生成订单id、返回课程信息与可用优惠方案
     *
     * @param courseIds 课程 ID集合
     * @return 订单confirm
     */
    OrderConfirmVO prePlaceOrder(List<Long> courseIds);
}
