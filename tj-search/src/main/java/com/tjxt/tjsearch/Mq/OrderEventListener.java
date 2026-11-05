package com.tjxt.tjsearch.Mq;

import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import com.tjxt.tjsearch.Service.ICourseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 消费支付与退款事件，分别增加或扣减课程销量；两类事件使用独立消费绑定。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class OrderEventListener {

    private final ICourseService courseService;

    /**
     * 订单支付成功：课程销量 +1。
     */
    @Bean
    public Consumer<OrderBasicDTO> listenOrderPay() {
        return order -> {
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                log.error("订单支付，异常消息，信息为空");
                return;
            }
            // 2.更新销量
            log.debug("处理订单支付消息：{}", order);
            courseService.updateCourseSold(order.getCourseIds(), 1);
        };
    }

    /**
     * 订单退款成功：课程销量 -1。
     */
    @Bean
    public Consumer<OrderBasicDTO> listenOrderRefund() {
        return order -> {
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                log.error("订单退款，异常消息，信息为空");
                return;
            }
            // 2.更新销量
            log.debug("处理订单退款消息：{}", order);
            courseService.updateCourseSold(order.getCourseIds(), -1);
        };
    }
}
