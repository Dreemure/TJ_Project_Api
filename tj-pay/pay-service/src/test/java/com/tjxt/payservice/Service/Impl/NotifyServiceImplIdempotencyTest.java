package com.tjxt.payservice.Service.Impl;

import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Model.Dto.WxNotifyData;
import com.tjxt.payservice.Service.IPayNotifyVerifier;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Service.IRefundOrderService;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 支付/退款回调的幂等单元测试：同一通知重复到达时只应写库并投递一次。
 * <p>纯 Mockito，不连 DB/MQ；验签器由 ObjectProvider 提供 mock，模拟验签已通过。</p>
 */
class NotifyServiceImplIdempotencyTest {

    private static final String WX_PAY_BODY = "<xml>wx-pay</xml>";
    private static final String WX_REFUND_BODY = "<xml>wx-refund</xml>";
    private static final long PAY_ORDER_ID = 1001L;
    private static final long PAY_ORDER_NO = 9001L;
    private static final long BIZ_ORDER_NO = 5001L;
    private static final long REFUND_ORDER_ID = 2001L;
    private static final long REFUND_ORDER_NO = 8001L;
    private static final long BIZ_REFUND_ORDER_NO = 3001L;
    private static final long USER_ID = 77L;
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 1, 1, 12, 0);

    private final IPayOrderService payOrderService = mock(IPayOrderService.class);
    private final IRefundOrderService refundOrderService = mock(IRefundOrderService.class);
    private final StreamMqHelper mqHelper = mock(StreamMqHelper.class);
    private final IPayNotifyVerifier verifier = mock(IPayNotifyVerifier.class);

    @SuppressWarnings("unchecked")
    private final ObjectProvider<IPayNotifyVerifier> verifierProvider = mock(ObjectProvider.class);

    private NotifyServiceImpl notifyService;

    @BeforeEach
    void setUp() {
        when(verifierProvider.getIfAvailable()).thenReturn(verifier);
        when(mqHelper.send(anyString(), any())).thenReturn(true);
        notifyService = new NotifyServiceImpl(payOrderService, refundOrderService, mqHelper, verifierProvider);
    }

    @Test
    void duplicateWxPayNotifyOnlyWritesAndSendsOnce() {
        when(verifier.parseWxPayNotify(WX_PAY_BODY)).thenReturn(WxNotifyData.builder()
                .payOrderNo(PAY_ORDER_NO)
                .amount(500)
                .successTime(PAID_AT)
                .build());
        // 第一次回调看到待支付单，第二次看到已支付单（幂等分支）
        when(payOrderService.queryByPayOrderNo(PAY_ORDER_NO))
                .thenReturn(waitingPayOrder(), paidPayOrder());
        when(payOrderService.markPayOrderSuccess(PAY_ORDER_ID, PAID_AT)).thenReturn(true);

        notifyService.handleWxPayNotify(WX_PAY_BODY);
        notifyService.handleWxPayNotify(WX_PAY_BODY);

        verify(payOrderService, times(1)).markPayOrderSuccess(PAY_ORDER_ID, PAID_AT);
        ArgumentCaptor<PayResultDTO> eventCaptor = ArgumentCaptor.forClass(PayResultDTO.class);
        verify(mqHelper, times(1)).send(eq(MqConstants.Binding.PAY_SUCCESS_OUT), eventCaptor.capture());
        PayResultDTO event = eventCaptor.getValue();
        assertThat(event.getStatus()).isEqualTo(PayResultDTO.SUCCESS);
        assertThat(event.getBizOrderId()).isEqualTo(BIZ_ORDER_NO);
        assertThat(event.getPayOrderNo()).isEqualTo(PAY_ORDER_NO);
        assertThat(event.getPayChannel()).isEqualTo("wxpay");
        assertThat(event.getSuccessTime()).isEqualTo(PAID_AT);
        verify(payOrderService, times(1)).markNotifyDelivered(PAY_ORDER_ID);
        verify(payOrderService, never()).markNotifyFailed(any());
    }

    @Test
    void duplicateAliPayNotifyOnlyWritesAndSendsOnce() {
        Map<String, String> params = new HashMap<>();
        params.put("trade_status", "TRADE_SUCCESS");
        params.put("out_trade_no", String.valueOf(PAY_ORDER_NO));
        params.put("total_amount", "5.00");
        params.put("notify_time", "2026-01-01 12:00:00");
        when(verifier.verifyAliPayNotify(params)).thenReturn(true);
        when(payOrderService.queryByPayOrderNo(PAY_ORDER_NO))
                .thenReturn(waitingPayOrder(), paidPayOrder());
        when(payOrderService.markPayOrderSuccess(PAY_ORDER_ID, PAID_AT)).thenReturn(true);

        notifyService.handleAliPayNotify(params);
        notifyService.handleAliPayNotify(params);

        verify(payOrderService, times(1)).markPayOrderSuccess(PAY_ORDER_ID, PAID_AT);
        verify(mqHelper, times(1)).send(eq(MqConstants.Binding.PAY_SUCCESS_OUT), any(PayResultDTO.class));
        verify(payOrderService, times(1)).markNotifyDelivered(PAY_ORDER_ID);
        verify(payOrderService, never()).markNotifyFailed(any());
    }

    @Test
    void duplicateWxRefundNotifyOnlyUpdatesAndSendsOnce() {
        when(verifier.parseWxRefundNotify(WX_REFUND_BODY)).thenReturn(WxNotifyData.builder()
                .refundOrderNo(REFUND_ORDER_NO)
                .refundStatus(RefundStatus.SUCCESS)
                .build());
        when(refundOrderService.queryByRefundOrderNo(REFUND_ORDER_NO))
                .thenReturn(unknownRefundOrder(), successRefundOrder());
        when(refundOrderService.markRefundStatusFromNotify(any(RefundOrder.class), eq(RefundStatus.SUCCESS), isNull()))
                .thenReturn(true);

        notifyService.handleWxPayRefundNotify(WX_REFUND_BODY);
        notifyService.handleWxPayRefundNotify(WX_REFUND_BODY);

        verify(refundOrderService, times(1))
                .markRefundStatusFromNotify(any(RefundOrder.class), eq(RefundStatus.SUCCESS), isNull());
        ArgumentCaptor<RefundResultDTO> eventCaptor = ArgumentCaptor.forClass(RefundResultDTO.class);
        verify(mqHelper, times(1)).send(eq(MqConstants.Binding.REFUND_CHANGE_OUT), eventCaptor.capture());
        RefundResultDTO event = eventCaptor.getValue();
        assertThat(event.getStatus()).isEqualTo(RefundResultDTO.SUCCESS);
        assertThat(event.getBizPayOrderId()).isEqualTo(BIZ_ORDER_NO);
        assertThat(event.getBizRefundOrderId()).isEqualTo(BIZ_REFUND_ORDER_NO);
        assertThat(event.getRefundOrderNo()).isEqualTo(REFUND_ORDER_NO);
        assertThat(event.getRefundChannel()).isEqualTo("ORIGINAL");
        verify(refundOrderService, times(1)).markNotifyDelivered(REFUND_ORDER_ID);
        verify(refundOrderService, never()).markNotifyFailed(any());
    }

    @Test
    void payNotifyForClosedPayOrderIsMarkedPendingManualHandling() {
        when(verifier.parseWxPayNotify(WX_PAY_BODY)).thenReturn(WxNotifyData.builder()
                .payOrderNo(PAY_ORDER_NO)
                .amount(500)
                .successTime(PAID_AT)
                .build());
        when(payOrderService.queryByPayOrderNo(PAY_ORDER_NO)).thenReturn(closedPayOrder());

        notifyService.handleWxPayNotify(WX_PAY_BODY);

        // 已关闭的支付单收到支付成功：记录待人工处理，不改支付状态、不投递
        org.mockito.ArgumentCaptor<PayOrder> captor =
                org.mockito.ArgumentCaptor.forClass(PayOrder.class);
        verify(payOrderService).updateById(captor.capture());
        PayOrder update = captor.getValue();
        org.junit.jupiter.api.Assertions.assertEquals(PAY_ORDER_ID, update.getId());
        org.junit.jupiter.api.Assertions.assertEquals(2, update.getNotifyStatus());
        org.junit.jupiter.api.Assertions.assertEquals("PAY_ORDER_CLOSED", update.getResultCode());
        verify(payOrderService, never()).markPayOrderSuccess(any(), any());
        verify(mqHelper, never()).send(anyString(), any());
    }

    private PayOrder waitingPayOrder() {
        return new PayOrder()
                .setId(PAY_ORDER_ID)
                .setBizOrderNo(BIZ_ORDER_NO)
                .setPayOrderNo(PAY_ORDER_NO)
                .setBizUserId(USER_ID)
                .setPayChannelCode("wxpay")
                .setAmount(500)
                .setStatus(PayStatus.WAIT_BUYER_PAY.getValue());
    }

    private PayOrder paidPayOrder() {
        return waitingPayOrder().setStatus(PayStatus.TRADE_SUCCESS.getValue());
    }

    private PayOrder closedPayOrder() {
        return waitingPayOrder().setStatus(PayStatus.TRADE_CLOSED.getValue());
    }

    private RefundOrder unknownRefundOrder() {
        return baseRefundOrder().setStatus(RefundStatus.UN_KNOWN.getValue());
    }

    private RefundOrder successRefundOrder() {
        return baseRefundOrder().setStatus(RefundStatus.SUCCESS.getValue());
    }

    private RefundOrder baseRefundOrder() {
        return new RefundOrder()
                .setId(REFUND_ORDER_ID)
                .setBizOrderNo(BIZ_ORDER_NO)
                .setBizRefundOrderNo(BIZ_REFUND_ORDER_NO)
                .setRefundOrderNo(REFUND_ORDER_NO)
                .setRefundChannel("ORIGINAL");
    }
}
