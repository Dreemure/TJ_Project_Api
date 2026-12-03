package com.tjxt.tjlearning.Mq;

import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjlearning.Service.ILearningLessonService;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 订单事件消费者（纯 Spring Cloud Stream 函数式，不再使用 Spring AMQP 的 {@code @RabbitListener}）。
 *
 * <p>输入绑定名遵循 SCSt 约定 {@code <函数名>-in-0}：</p>
 * <ul>
 *     <li>{@code listenLessonPay-in-0} → {@code order.topic} / {@code order.pay}</li>
 *     <li>{@code listenLessonRefund-in-0} → {@code order.topic} / {@code order.refund}</li>
 * </ul>
 * <p>对应的 destination / group / binding-routing-key 配在
 * {@code docker/nacos/learning-service.yaml}；改方法名必须同步改该文件与
 * {@code spring.cloud.function.definition}。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class LessonChangeListener {

    private final ILearningLessonService lessonService;

    /**
     * 订单支付成功：把已购课程加入学员课表。
     * @return 消费者
     */
    @Bean
    public Consumer<OrderBasicDTO> listenLessonPay() {
        return order -> {
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                // 数据有误，无需处理
                log.error("接收到MQ消息有误，订单数据为空");
                return;
            }
            // 2.添加课程
            log.debug("监听到用户{}的订单{}，需要添加课程{}到课表中", order.getUserId(), order.getOrderId(), order.getCourseIds());
            String eventId = "order.pay:" + order.getOrderId();
            lessonService.addUserLessons(order.getUserId(), order.getCourseIds(), eventId);
        };
    }

    /**
     * 订单退款成功：把课程从学员课表移除。
     * @return 消费者
     */
    @Bean
    public Consumer<OrderBasicDTO> listenLessonRefund() {
        return order -> {
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                log.error("接收到MQ消息有误，订单数据为空");
                return;
            }
            // 2.移除课程
            log.debug("监听到用户{}的订单{}要退款，需要删除课程{}", order.getUserId(), order.getOrderId(), order.getCourseIds());
            String eventId = "order.refund:" + order.getOrderId();
            lessonService.deleteCourseFromLesson(order.getUserId(), order.getCourseIds().get(0), eventId);
        };
    }
}
