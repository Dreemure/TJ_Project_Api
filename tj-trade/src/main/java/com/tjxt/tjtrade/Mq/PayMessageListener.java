package com.tjxt.tjtrade.Mq;

import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Outbox.IdempotentConsumer;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxStreamPublisher;
import com.tjxt.tjtrade.Model.Dto.OrderDelayQueryDTO;
import com.tjxt.tjtrade.Service.IOrderService;
import com.tjxt.tjtrade.Service.IPayService;
import com.tjxt.tjtrade.Service.IRefundApplyService;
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
 * 消费支付成功、退款状态和延迟查单消息。
 * <p>函数名与 Nacos 绑定配置同步，各类事件使用独立消费组。</p>
 * <p>支付/退款消息按 {@code outboxEventId} 做消费端去重：outbox 是 at-least-once，
 * relay 在 publish 后、标记前宕机或租约丢失会重投，重复消息直接 ACK 跳过。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class PayMessageListener {

    private final IOrderService orderService;
    private final IRefundApplyService refundApplyService;
    private final IPayService payService;
    private final IdempotentConsumer idempotentConsumer;
    private final PlatformTransactionManager transactionManager;

    /**
     * 支付成功：更新订单与订单明细状态，并发"报名成功"MQ（tj-learning 的 {@code listenLessonPay} 消费）。
     * <p>对应老项目的 {@code PayMessageHandler#listenPaySuccess}。</p>
     * <p>幂等：消息头带 {@code outboxEventId} 时先登记 {@code trade/pay.success/<id>}，重复投递直接 ACK；
     * 没有该头（手动回放/老消息）只 WARN 一次，继续交给订单状态迁移兜底。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<Message<PayResultDTO>> listenPaySuccess() {
        // 原：
        // public Consumer<PayResultDTO> listenPaySuccess() {
        //     return payResult -> {
        //         log.debug("收到支付成功通知：{}", payResult);
        //         if (payResult == null) {
        //             log.error("接收到 MQ 消息有误，支付结果为空");
        //             return;
        //         }
        //         orderService.handlePaySuccess(payResult);
        //     };
        // }
        AtomicBoolean missingHeaderWarned = new AtomicBoolean(false);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        return message -> {
            PayResultDTO payResult = message == null ? null : message.getPayload();
            log.debug("收到支付成功通知：{}", payResult);
            if (payResult == null) {
                log.error("接收到 MQ 消息有误，支付结果为空");
                return;
            }
            String outboxEventId = outboxEventIdOf(message);
            if (outboxEventId == null) {
                warnMissingOutboxEventIdOnce(missingHeaderWarned, "pay.success");
                orderService.handlePaySuccess(payResult);
                return;
            }
            Boolean consumed = transaction.execute(status -> {
                if (!idempotentConsumer.tryConsume("trade", "pay.success", outboxEventId)) {
                    return Boolean.FALSE;
                }
                orderService.handlePaySuccess(payResult);
                return Boolean.TRUE;
            });
            if (Boolean.FALSE.equals(consumed)) {
                log.info("支付成功消息重复投递，跳过：outboxEventId={}", outboxEventId);
            }
        };
    }

    /**
     * 退款结果变更：写退款单/明细状态，退款成功时发"退款成功"MQ 通知学员退课。
     * <p>对应老项目的 {@code PayMessageHandler#listenRefundResult}。</p>
     * <p>幂等：消息头带 {@code outboxEventId} 时先登记 {@code trade/pay.refund.success/<id>}，重复投递直接 ACK；
     * 没有该头时只 WARN 一次，继续交给退款单状态迁移兜底。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<Message<RefundResultDTO>> listenRefundResult() {
        // 原：
        // public Consumer<RefundResultDTO> listenRefundResult() {
        //     return refundResult -> {
        //         log.debug("收到退款变更成功通知：{}", refundResult);
        //         if (refundResult == null) {
        //             log.error("接收到 MQ 消息有误，退款结果为空");
        //             return;
        //         }
        //         refundApplyService.handleRefundResult(refundResult);
        //     };
        // }
        AtomicBoolean missingHeaderWarned = new AtomicBoolean(false);
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        return message -> {
            RefundResultDTO refundResult = message == null ? null : message.getPayload();
            log.debug("收到退款变更成功通知：{}", refundResult);
            if (refundResult == null) {
                log.error("接收到 MQ 消息有误，退款结果为空");
                return;
            }
            String outboxEventId = outboxEventIdOf(message);
            if (outboxEventId == null) {
                warnMissingOutboxEventIdOnce(missingHeaderWarned, "pay.refund.success");
                refundApplyService.handleRefundResult(refundResult);
                return;
            }
            Boolean consumed = transaction.execute(status -> {
                if (!idempotentConsumer.tryConsume("trade", "pay.refund.success", outboxEventId)) {
                    return Boolean.FALSE;
                }
                refundApplyService.handleRefundResult(refundResult);
                return Boolean.TRUE;
            });
            if (Boolean.FALSE.equals(consumed)) {
                log.info("退款结果消息重复投递，跳过：outboxEventId={}", outboxEventId);
            }
        };
    }

    /**
     * 订单支付结果延迟查询：查询支付状态，未支付则重投延迟消息，档位耗尽则超时取消订单。
     * <p>对应老项目的 {@code PayMessageHandler#listenOrderDelayQueryMessage}。</p>
     * @return 消费者
     */
    @Bean
    public Consumer<OrderDelayQueryDTO> listenOrderDelayQuery() {
        return message -> {
            log.debug("收到订单延迟查询通知：{}", message);
            if (message == null) {
                log.error("接收到 MQ 消息有误，订单延迟查询消息为空");
                return;
            }
            payService.queryPayResult(message);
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
            log.warn("{} 消息缺少 {} 头（手动回放或老消息），本次跳过 processed_event 去重，仅靠业务状态兜底",
                    eventType, OutboxStreamPublisher.EVENT_ID_HEADER);
        }
    }
}
