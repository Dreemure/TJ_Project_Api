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
 * 消费支付成功、退款状态和延迟查单消息。
 * <p>函数名与 Nacos 绑定配置同步，各类事件使用独立消费组。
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
     * @return 消费者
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
     * @return 消费者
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
}
