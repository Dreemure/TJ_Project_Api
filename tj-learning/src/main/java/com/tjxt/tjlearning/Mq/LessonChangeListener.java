package com.tjxt.tjlearning.Mq;

import com.tjxt.tjcommon.Autoconfigure.Outbox.IdempotentConsumer;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxStreamPublisher;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjlearning.Service.ILearningLessonService;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.atomic.AtomicBoolean;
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
 * <p>支付事件按 {@code outboxEventId} 做消费端去重：outbox 至少一次投递，重复消息直接 ACK；
 * 业务侧仍有 {@code mq_consume_record} 认领与 {@code uk_user_course} 唯一键兜底。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class LessonChangeListener {

    private final ILearningLessonService lessonService;
    private final IdempotentConsumer idempotentConsumer;
    private final PlatformTransactionManager transactionManager;

    /**
     * 订单支付成功：把已购课程加入学员课表。
     * <p>消息头带 {@code outboxEventId} 时先登记 {@code learning/order.pay/<id>}，重复投递直接 ACK；
     * 没有该头（手动回放/老消息）只 WARN 一次，继续走业务侧幂等。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<Message<OrderBasicDTO>> listenLessonPay() {
        // 原：
        // public Consumer<OrderBasicDTO> listenLessonPay() {
        //     return order -> {
        //         if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
        //             log.error("接收到MQ消息有误，订单数据为空");
        //             return;
        //         }
        //         log.debug("监听到用户{}的订单{}，需要添加课程{}到课表中", order.getUserId(), order.getOrderId(), order.getCourseIds());
        //         String eventId = "order.pay:" + order.getOrderId();
        //         lessonService.addUserLessons(order.getUserId(), order.getCourseIds(), eventId);
        //     };
        // }
        AtomicBoolean missingHeaderWarned = new AtomicBoolean(false);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        return message -> {
            OrderBasicDTO order = message == null ? null : message.getPayload();
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                // 数据有误，无需处理
                log.error("接收到MQ消息有误，订单数据为空");
                return;
            }
            String outboxEventId = outboxEventIdOf(message);
            // 2.添加课程（processed_event 与业务写入同事务：业务失败回滚标记，消息可重投）
            String eventId = "order.pay:" + order.getOrderId();
            if (outboxEventId == null) {
                warnMissingOutboxEventIdOnce(missingHeaderWarned, "order.pay");
                log.debug("监听到用户{}的订单{}，需要添加课程{}到课表中", order.getUserId(), order.getOrderId(), order.getCourseIds());
                lessonService.addUserLessons(order.getUserId(), order.getCourseIds(), eventId);
                return;
            }
            Boolean consumed = transaction.execute(status -> {
                if (!idempotentConsumer.tryConsume("learning", "order.pay", outboxEventId)) {
                    return Boolean.FALSE;
                }
                log.debug("监听到用户{}的订单{}，需要添加课程{}到课表中", order.getUserId(), order.getOrderId(), order.getCourseIds());
                lessonService.addUserLessons(order.getUserId(), order.getCourseIds(), eventId);
                return Boolean.TRUE;
            });
            if (Boolean.FALSE.equals(consumed)) {
                log.info("订单支付事件重复投递，跳过：outboxEventId={}", outboxEventId);
            }
        };
    }

    /**
     * 订单退款成功：把课程从学员课表移除。
     * @return 消费者
     */
    @Bean
    public Consumer<Message<OrderBasicDTO>> listenLessonRefund() {
        // 原：
        // public Consumer<OrderBasicDTO> listenLessonRefund() {
        //     return order -> {
        //         if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
        //             log.error("接收到MQ消息有误，订单数据为空");
        //             return;
        //         }
        //         String eventId = "order.refund:" + order.getOrderId();
        //         lessonService.deleteCourseFromLesson(order.getUserId(), order.getCourseIds().get(0), eventId);
        //     };
        // }
        AtomicBoolean missingHeaderWarned = new AtomicBoolean(false);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        return message -> {
            OrderBasicDTO order = message == null ? null : message.getPayload();
            // 1.健壮性处理
            if (order == null || order.getUserId() == null || CollUtils.isEmpty(order.getCourseIds())) {
                log.error("接收到MQ消息有误，订单数据为空");
                return;
            }
            // 2.移除课程（processed_event 与业务写入同事务；重复投递直接 ACK）
            String eventId = "order.refund:" + order.getOrderId();
            String outboxEventId = outboxEventIdOf(message);
            if (outboxEventId == null) {
                warnMissingOutboxEventIdOnce(missingHeaderWarned, "order.refund");
                log.debug("监听到用户{}的订单{}要退款，需要删除课程{}", order.getUserId(), order.getOrderId(), order.getCourseIds());
                lessonService.deleteCourseFromLesson(order.getUserId(), order.getCourseIds().get(0), eventId);
                return;
            }
            Boolean consumed = transaction.execute(status -> {
                if (!idempotentConsumer.tryConsume("learning", "order.refund", outboxEventId)) {
                    return Boolean.FALSE;
                }
                log.debug("监听到用户{}的订单{}要退款，需要删除课程{}", order.getUserId(), order.getOrderId(), order.getCourseIds());
                lessonService.deleteCourseFromLesson(order.getUserId(), order.getCourseIds().get(0), eventId);
                return Boolean.TRUE;
            });
            if (Boolean.FALSE.equals(consumed)) {
                log.info("订单退款事件重复投递，跳过：outboxEventId={}", outboxEventId);
            }
        };
    }

    /**
     * 读取 outbox 事件 id，兼容 header 值为 Long/Integer/String 的情况。
     *
     * @return 去重 id；header 缺失或为空时返回 null
     */
    private static String outboxEventIdOf(Message<?> message) {
        if (message == null) {
            return null;
        }
        Object value = message.getHeaders().get(OutboxStreamPublisher.EVENT_ID_HEADER);
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    /**
     * 缺少 outboxEventId 时只告警一次，避免手动回放/老消息刷日志。
     */
    private static void warnMissingOutboxEventIdOnce(AtomicBoolean warned, String eventType) {
        if (warned.compareAndSet(false, true)) {
            log.warn("{} 消息缺少 {} 头（手动回放或老消息），本次跳过 processed_event 去重，仅靠业务幂等兜底",
                    eventType, OutboxStreamPublisher.EVENT_ID_HEADER);
        }
    }
}
