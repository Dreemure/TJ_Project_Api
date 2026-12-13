package com.tjxt.tjtrade.Service.Impl;

import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Enums.OrderCancelReason;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_ALREADY_FINISH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 超时关单与支付回调并发、重复支付回调的单元测试。
 * <p>只 mock 数据库/明细/outbox/MQ，不连真实 DB 与 MQ；两个入口各自用「带原状态条件」的
 * 更新抬状态，本类验证两种先后顺序下谁胜出、事件是否重复，以及已关闭订单收到支付成功时的现状。</p>
 */
class OrderServiceImplPayCloseRaceTest {

    private static final long ORDER_ID = 9001L;
    private static final long USER_ID = 1001L;
    private static final long COURSE_ID = 301L;
    private static final long PAY_ORDER_NO = 8001L;
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 1, 1, 12, 0);

    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final IOrderDetailService detailService = mock(IOrderDetailService.class);
    private final StreamMqHelper mqHelper = mock(StreamMqHelper.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);

    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        UserContext.removeUser();
        orderService = new OrderServiceImpl(
                null,
                detailService,
                null,
                new TradeProperties(),
                mqHelper,
                null,
                outboxWriter);
        ReflectionTestUtils.setField(orderService, "baseMapper", orderMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    void timeoutCloseThenPayCallbackKeepsClosedAndWritesSingleCloseEvent() {
        // 关单先抢到（更新 1 行）；随后回调的条件更新碰到已关闭状态，更新 0 行
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder(), closedOrder());
        when(orderMapper.update(any(), any())).thenReturn(1, 0);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.TIME_OUT);
        orderService.handlePaySuccess(payResult());

        verify(outboxWriter, times(1)).append(eq("order"), eq(String.valueOf(ORDER_ID)),
                eq("trade.order.timeout"), anyString());
        verify(detailService).updateStatusByOrderId(ORDER_ID, OrderStatus.CLOSED.getValue());
        verify(detailService, never()).markDetailSuccessByOrderId(any(), anyString(), any());
        verify(detailService, never()).queryCourseIdsByOrderId(any());
        verifyNoInteractions(mqHelper);
        // 取消与回调各尝试一次条件更新，回调那次没有改写任何行
        verify(orderMapper, times(2)).update(any(), any());
    }

    @Test
    void payCallbackThenTimeoutCloseRejectsCloseAndSendsPayEventOnce() {
        // 回调先抢到（更新 1 行）；随后关单在状态判断处发现已支付，直接抛业务异常
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder(), paidOrder());
        when(orderMapper.update(any(), any())).thenReturn(1);
        when(detailService.queryCourseIdsByOrderId(ORDER_ID)).thenReturn(List.of(COURSE_ID));
        when(mqHelper.send(anyString(), any())).thenReturn(true);

        orderService.handlePaySuccess(payResult());

        ArgumentCaptor<OrderBasicDTO> eventCaptor = ArgumentCaptor.forClass(OrderBasicDTO.class);
        verify(mqHelper).send(eq(MqConstants.Binding.ORDER_PAY_OUT), eventCaptor.capture());
        assertThat(eventCaptor.getValue().getOrderId()).isEqualTo(ORDER_ID);
        assertThat(eventCaptor.getValue().getUserId()).isEqualTo(USER_ID);
        assertThat(eventCaptor.getValue().getCourseIds()).containsExactly(COURSE_ID);
        assertThat(eventCaptor.getValue().getFinishTime()).isEqualTo(PAID_AT);
        verify(detailService).markDetailSuccessByOrderId(ORDER_ID, "wxpay", PAID_AT);

        assertThatThrownBy(() -> orderService.cancelOrder(ORDER_ID, OrderCancelReason.TIME_OUT))
                .isInstanceOf(BizIllegalException.class)
                .hasMessage(ORDER_ALREADY_FINISH);

        verify(detailService, never()).updateStatusByOrderId(any(), any());
        verifyNoInteractions(outboxWriter);
        verify(orderMapper, times(1)).update(any(), any());
    }

    @Test
    void duplicatePayCallbackDoesNotWriteAgain() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder(), paidOrder());
        when(orderMapper.update(any(), any())).thenReturn(1, 0);
        when(detailService.queryCourseIdsByOrderId(ORDER_ID)).thenReturn(List.of(COURSE_ID));
        when(mqHelper.send(anyString(), any())).thenReturn(true);

        orderService.handlePaySuccess(payResult());
        orderService.handlePaySuccess(payResult());

        // 第二次回调不会再次写订单/明细
        verify(detailService, times(1)).markDetailSuccessByOrderId(ORDER_ID, "wxpay", PAID_AT);
        verifyNoInteractions(outboxWriter);
        // 重复回调不再重发 order.pay，避免同一订单重复投递
        verify(mqHelper, times(1)).send(eq(MqConstants.Binding.ORDER_PAY_OUT), any(OrderBasicDTO.class));
    }

    @Test
    void paySuccessForClosedOrderWritesCompensationEvent() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(closedOrder());
        when(orderMapper.update(any(), any())).thenReturn(0);

        orderService.handlePaySuccess(payResult());

        verify(orderMapper, times(1)).update(any(), any());
        verify(detailService, never()).markDetailSuccessByOrderId(any(), anyString(), any());
        verify(detailService, never()).queryCourseIdsByOrderId(any());
        verifyNoInteractions(mqHelper);
        verify(outboxWriter, times(1)).append(
                eq("order"), eq(String.valueOf(ORDER_ID)), eq("trade.pay.after_close"), anyString());
    }

    private PayResultDTO payResult() {
        return PayResultDTO.builder()
                .status(PayResultDTO.SUCCESS)
                .msg(PayResultDTO.OK)
                .bizOrderId(ORDER_ID)
                .payOrderNo(PAY_ORDER_NO)
                .payChannel("wxpay")
                .successTime(PAID_AT)
                .build();
    }

    private Order pendingOrder() {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setUserId(USER_ID);
        order.setStatus(OrderStatus.NO_PAY.getValue());
        order.setTotalAmount(10000);
        order.setDiscountAmount(1000);
        order.setRealAmount(9000);
        order.setCouponIds(List.of());
        return order;
    }

    private Order paidOrder() {
        Order order = pendingOrder();
        order.setStatus(OrderStatus.PAYED.getValue());
        order.setPayTime(PAID_AT);
        order.setPayChannel("wxpay");
        order.setPayOrderNo(PAY_ORDER_NO);
        return order;
    }

    private Order closedOrder() {
        Order order = pendingOrder();
        order.setStatus(OrderStatus.CLOSED.getValue());
        order.setCloseTime(LocalDateTime.now());
        return order;
    }
}
