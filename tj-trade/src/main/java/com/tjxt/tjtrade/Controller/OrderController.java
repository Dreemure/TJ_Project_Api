package com.tjxt.tjtrade.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjtrade.Enums.OrderCancelReason;
import com.tjxt.tjtrade.Model.Dto.PlaceOrderDTO;
import com.tjxt.tjtrade.Model.Query.OrderPageQuery;
import com.tjxt.tjtrade.Model.Vo.OrderConfirmVO;
import com.tjxt.tjtrade.Model.Vo.OrderPageVO;
import com.tjxt.tjtrade.Model.Vo.OrderVO;
import com.tjxt.tjtrade.Model.Vo.PlaceOrderResultVO;
import com.tjxt.tjtrade.Service.IOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * <p>
 * 订单 前端控制器
 * </p>
 * <p>移植自老项目 {@code com.tianji.trade.controller.OrderController}，路径加 {@code /v2} 前缀。</p>
 */
@Tag(name = "订单相关接口", description = "下单、查询、取消、删除订单")
@RestController
@RequestMapping("/v2/orders")
@RequiredArgsConstructor
public class OrderController {

    private final IOrderService orderService;

    /**
     * 分页查询我的订单
     *
     * @param pageQuery 分页和筛选条件
     * @return 订单分页结果
     */
    @Operation(summary = "分页查询我的订单")
    @GetMapping("page")
    public PageDTO<OrderPageVO> queryMyOrderPage(OrderPageQuery pageQuery) {
        return orderService.queryMyOrderPage(pageQuery);
    }

    /**
     * 根据id查询订单详细信息
     *
     * @param id 订单id
     * @return 订单
     */
    @Operation(summary = "根据id查询订单详细信息")
    @GetMapping("/{id}")
    public OrderVO queryOrderById(@Parameter(description = "订单id") @PathVariable("id") Long id) {
        return orderService.queryOrderById(id);
    }

    /**
     * 查询订单支付状态
     *
     * @param orderId 订单id
     * @return place订单结果
     */
    @Operation(summary = "查询订单支付状态")
    @GetMapping("/{id}/status")
    public PlaceOrderResultVO queryOrderStatus(@Parameter(description = "订单id") @PathVariable("id") Long orderId) {
        return orderService.queryOrderStatus(orderId);
    }

    /**
     * 预下单：生成订单id，确认订单可用优惠券信息
     *
     * @param courseIds 课程 ID集合
     * @return 订单confirm
     */
    @Operation(summary = "预下单接口，生成订单id，确认订单可用优惠券信息")
    @GetMapping("prePlaceOrder")
    public OrderConfirmVO prePlaceOrder(@RequestParam("courseIds") List<Long> courseIds) {
        return orderService.prePlaceOrder(courseIds);
    }

    /**
     * 下单
     *
     * @param placeOrderDTO 调用方传入的place订单数据
     * @return place订单结果
     */
    @Operation(summary = "下单接口")
    @PostMapping("placeOrder")
    public PlaceOrderResultVO placeOrder(@RequestBody @Validated PlaceOrderDTO placeOrderDTO) {
        return orderService.placeOrder(placeOrderDTO);
    }

    /**
     * 免费课立刻报名
     *
     * @param courseId 免费课程id
     * @return place订单结果
     */
    @Operation(summary = "免费课立刻报名接口")
    @PostMapping("/freeCourse/{courseId}")
    public PlaceOrderResultVO enrolledFreeCourse(
            @Parameter(description = "免费课程id") @PathVariable("courseId") Long courseId) {
        return orderService.enrolledFreeCourse(courseId);
    }

    /**
     * 取消订单
     *
     * @param orderId 要取消订单的id
     */
    @Operation(summary = "取消订单接口")
    @PutMapping("/{id}/cancel")
    public void cancelOrder(@Parameter(description = "要取消订单的id") @PathVariable("id") Long orderId) {
        orderService.cancelOrder(orderId, OrderCancelReason.USER_CANCEL);
    }

    /**
     * 删除订单
     *
     * @param id 要删除的订单id
     */
    @Operation(summary = "删除订单接口")
    @DeleteMapping("/{id}")
    public void deleteOrder(@Parameter(description = "要删除的订单id") @PathVariable("id") Long id) {
        orderService.deleteOrder(id);
    }
}
