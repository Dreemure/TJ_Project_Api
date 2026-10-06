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
 * 订单事件消费者（纯 Spring Cloud Stream 函数式）。
 *
 * <p><b>与老项目的对应关系</b>：老 {@code OrderEventListener} 监听 {@code order.topic} 的
 * {@code order.pay}/{@code order.refund}，分别把课程的 sold +1/-1；新项目改成 {@code @Bean Consumer<OrderBasicDTO>}：</p>
 * <ul>
 *     <li>{@code listenOrderPay-in-0} → {@code order.topic} / {@code order.pay}</li>
 *     <li>{@code listenOrderRefund-in-0} → {@code order.topic} / {@code order.refund}</li>
 * </ul>
 *
 * <p><b>载荷类型</b>：{@code com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO}（老项目的
 * {@code com.tianji.api.dto.trade.OrderBasicDTO} 在新项目里的对应物），
 * 与 tj-learning 的 {@code LessonChangeListener} 用的是同一个类、同一套编解码，
 * 且同样做"空消息 + 空字段"三道判空（MQ 载荷是外部输入，不能信任）。</p>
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
