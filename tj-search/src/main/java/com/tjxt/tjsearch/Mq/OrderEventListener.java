package com.tjxt.tjsearch.Mq;

import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import com.tjxt.tjsearch.Service.ICourseService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;
import java.util.function.Consumer;

/**
 * 消费支付与退款事件，分别增加或扣减课程销量；两类事件使用独立消费绑定。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class OrderEventListener {

    private final ICourseService courseService;
    private final StringRedisTemplate redisTemplate;

    /**
     * 订单支付成功：课程销量 +1。
     * @return 消费者
     */
    @Bean
    public Consumer<OrderBasicDTO> listenOrderPay() {
        return order -> {
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                log.error("订单支付，异常消息，信息为空");
                return;
            }
            if (!claimEvent("pay", order)) {
                return;
            }
            // 2.更新销量
            log.debug("处理订单支付消息：{}", order);
            courseService.updateCourseSold(order.getCourseIds(), 1);
        };
    }

    /**
     * 订单退款成功：课程销量 -1。
     * @return 消费者
     */
    @Bean
    public Consumer<OrderBasicDTO> listenOrderRefund() {
        return order -> {
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                log.error("订单退款，异常消息，信息为空");
                return;
            }
            if (!claimEvent("refund", order)) {
                return;
            }
            // 2.更新销量
            log.debug("处理订单退款消息：{}", order);
            courseService.updateCourseSold(order.getCourseIds(), -1);
        };
    }

    /**
     * 搜索索引没有本地业务表可以记录消费状态，使用 Redis 短期保存订单事件键。
     * 交易服务重投同一事件时不会重复增加或扣减销量。
     */
    private boolean claimEvent(String type, OrderBasicDTO order) {
        String eventKey = "search:order-event:" + type + ":" + order.getOrderId()
                + ":" + order.getCourseIds();
        Boolean claimed = redisTemplate.opsForValue()
                .setIfAbsent(eventKey, "1", Duration.ofDays(30));
        if (!Boolean.TRUE.equals(claimed)) {
            log.debug("搜索订单事件重复消费，eventKey={}", eventKey);
            return false;
        }
        return true;
    }
}
