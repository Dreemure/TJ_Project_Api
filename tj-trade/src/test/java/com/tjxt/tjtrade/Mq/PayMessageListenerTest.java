package com.tjxt.tjtrade.Mq;

import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Outbox.IdempotentConsumer;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxStreamPublisher;
import com.tjxt.tjtrade.Service.IOrderService;
import com.tjxt.tjtrade.Service.IPayService;
import com.tjxt.tjtrade.Service.IRefundApplyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 支付/退款消费者的 outboxEventId 去重测试：重复投递只 ACK，不再调业务处理。
 */
class PayMessageListenerTest {

    private IOrderService orderService;
    private IRefundApplyService refundApplyService;
    private IPayService payService;
    private IdempotentConsumer idempotentConsumer;
    private PayMessageListener listener;

    private static PlatformTransactionManager transactionManager() {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(org.mockito.ArgumentMatchers.any())).thenReturn(new SimpleTransactionStatus());
        return manager;
    }

    @BeforeEach
    void setUp() {
        orderService = mock(IOrderService.class);
        refundApplyService = mock(IRefundApplyService.class);
        payService = mock(IPayService.class);
        idempotentConsumer = mock(IdempotentConsumer.class);
        listener = new PayMessageListener(orderService, refundApplyService, payService, idempotentConsumer, transactionManager());
    }

    @Test
    void duplicatePaySuccessIsAckedWithoutBusinessCall() {
        PayResultDTO dto = payResult();
        when(idempotentConsumer.tryConsume("trade", "pay.success", "88")).thenReturn(false);

        listener.listenPaySuccess().accept(message(dto, 88L));

        verify(idempotentConsumer).tryConsume("trade", "pay.success", "88");
        verify(orderService, never()).handlePaySuccess(dto);
    }

    @Test
    void firstPaySuccessCallsBusiness() {
        PayResultDTO dto = payResult();
        when(idempotentConsumer.tryConsume("trade", "pay.success", "88")).thenReturn(true);

        listener.listenPaySuccess().accept(message(dto, 88L));

        verify(orderService).handlePaySuccess(dto);
    }

    @Test
    void paySuccessWithoutOutboxHeaderStillCallsBusiness() {
        PayResultDTO dto = payResult();

        listener.listenPaySuccess().accept(MessageBuilder.withPayload(dto).build());

        verify(orderService).handlePaySuccess(dto);
        verifyNoInteractions(idempotentConsumer);
    }

    @Test
    void duplicateRefundResultIsAckedWithoutBusinessCall() {
        RefundResultDTO dto = RefundResultDTO.success().bizRefundOrderId(9L).build();
        when(idempotentConsumer.tryConsume("trade", "pay.refund.success", "99")).thenReturn(false);

        listener.listenRefundResult().accept(message(dto, 99L));

        verify(idempotentConsumer).tryConsume("trade", "pay.refund.success", "99");
        verify(refundApplyService, never()).handleRefundResult(dto);
    }

    @Test
    void firstRefundResultCallsBusiness() {
        RefundResultDTO dto = RefundResultDTO.success().bizRefundOrderId(9L).build();
        when(idempotentConsumer.tryConsume("trade", "pay.refund.success", "99")).thenReturn(true);

        listener.listenRefundResult().accept(message(dto, 99L));

        verify(refundApplyService).handleRefundResult(dto);
    }

    @Test
    void refundWithoutOutboxHeaderStillCallsBusiness() {
        RefundResultDTO dto = RefundResultDTO.success().bizRefundOrderId(9L).build();

        listener.listenRefundResult().accept(MessageBuilder.withPayload(dto).build());

        verify(refundApplyService).handleRefundResult(dto);
        verifyNoInteractions(idempotentConsumer);
    }

    private static PayResultDTO payResult() {
        return PayResultDTO.builder().status(PayResultDTO.SUCCESS).msg(PayResultDTO.OK).bizOrderId(11L).build();
    }

    private static <T> Message<T> message(T payload, long outboxEventId) {
        return MessageBuilder.withPayload(payload)
                .setHeader(OutboxStreamPublisher.EVENT_ID_HEADER, outboxEventId)
                .build();
    }
}
