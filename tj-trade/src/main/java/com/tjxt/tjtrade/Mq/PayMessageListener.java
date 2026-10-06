package com.tjxt.tjtrade.Mq;

import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.tjtrade.Model.Dto.OrderDelayQueryDTO;
import com.tjxt.tjtrade.Service.IOrderService;
import com.tjxt.tjtrade.Service.IPayService;
import com.tjxt.tjtrade.Service.IRefundApplyService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 支付/退款消息消费者（纯 Spring Cloud Stream 函数式，替代老项目的
 * {@code handler/PayMessageHandler} 里的 3 个 {@code @RabbitListener}）。
 *
 * <p>输入绑定名遵循 SCSt 约定 {@code <函数名>-in-0}（绑定名常量见
 * {@code Constants/TradeMqConstants.Binding}）：</p>
 * <ul>
 *     <li>{@code listenPaySuccess-in-0} → {@code pay.topic} / {@code pay.success}（生产端 tj-pay）</li>
 *     <li>{@code listenRefundResult-in-0} → {@code pay.topic} / {@code refund.status.change}（生产端 tj-pay）</li>
 *     <li>{@code listenOrderDelayQuery-in-0} → {@code trade.delay.topic} / {@code delay.order.query}
 *         （自产自消：延迟消息由 {@code PayServiceImpl#applyPayOrder} 投递）</li>
 * </ul>
 *
 * <p>对应的 destination / group / binding-routing-key 配在
 * {@code docker/nacos/trade-service.yaml}；<b>改方法名必须同步改</b>该文件的
 * {@code spring.cloud.function.definition}、{@code spring.cloud.stream.bindings}、
 * {@code spring.cloud.stream.rabbit.bindings} 三处，以及本类的绑定名常量
 * —— 少改一处消息就会静默丢失（见 docs/mq.md 第 2 节规则 3）。</p>
 *
 * <p>三个消费者用三个不同的 group：同一 group 就是同一条队列，消息会在处理器之间轮询、落错地方。</p>
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class PayMessageListener {

    private final IOrderService orderService;
    private final IRefundApplyService refundApplyService;
    private final IPayService payService;

    /**
     * 支付成功：更新订单与订单明细状态，并发"报名成功"MQ（tj-learning 的 {@code listenLessonPay} 消费）。
     * <p>对应老项目的 {@code PayMessageHandler#listenPaySuccess}。</p>
     */
    @Bean
    public Consumer<PayResultDTO> listenPaySuccess() {
        return payResult -> {
            log.debug("收到支付成功通知：{}", payResult);
            if (payResult == null) {
                log.error("接收到 MQ 消息有误，支付结果为空");
                return;
            }
            orderService.handlePaySuccess(payResult);
        };
    }

    /**
     * 退款结果变更：写退款单/明细状态，退款成功时发"退款成功"MQ 通知学员退课。
     * <p>对应老项目的 {@code PayMessageHandler#listenRefundResult}。</p>
     */
    @Bean
    public Consumer<RefundResultDTO> listenRefundResult() {
        return refundResult -> {
            log.debug("收到退款变更成功通知：{}", refundResult);
            if (refundResult == null) {
                log.error("接收到 MQ 消息有误，退款结果为空");
                return;
            }
            refundApplyService.handleRefundResult(refundResult);
        };
    }

    /**
     * 订单支付结果延迟查询：查询支付状态，未支付则重投延迟消息，档位耗尽则超时取消订单。
     * <p>对应老项目的 {@code PayMessageHandler#listenOrderDelayQueryMessage}。</p>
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
}
