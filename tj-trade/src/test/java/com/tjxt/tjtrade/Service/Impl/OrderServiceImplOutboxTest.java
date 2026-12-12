package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;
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
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 订单关闭 / 超时落库后写 outbox 的单元测试。
 * <p>只 mock 数据库与 outbox 写入端，不连 MQ/DB；验证事件类型、聚合 id、payload 关键字段，
 * 以及"先更新状态、后写事件"的顺序。</p>
 */
class OrderServiceImplOutboxTest {

    private static final long ORDER_ID = 9001L;
    private static final long USER_ID = 1001L;

    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final IOrderDetailService detailService = mock(IOrderDetailService.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);

    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        UserContext.removeUser();
        // 只关心取消链路：课程/购物车/MQ/促销客户端在 cancelOrder 中不会被用到
        orderService = new OrderServiceImpl(
                null,
                detailService,
                null,
                new TradeProperties(),
                null,
                null,
                outboxWriter);
        ReflectionTestUtils.setField(orderService, "baseMapper", orderMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    void userCancelAppendsClosedEventAfterStatusUpdate() {
        UserContext.setUser(USER_ID);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());
        when(orderMapper.update(any(), any())).thenReturn(1);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL);

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(
                eq("order"),
                eq(String.valueOf(ORDER_ID)),
                eq("trade.order.closed"),
                payloadCaptor.capture());

        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("orderId")).isEqualTo(ORDER_ID);
        assertThat(payload.getString("bizOrderNo")).isEqualTo(String.valueOf(ORDER_ID));
        assertThat(payload.getLongValue("userId")).isEqualTo(USER_ID);
        assertThat(payload.getIntValue("finalAmount")).isEqualTo(9000);
        assertThat(payload.getIntValue("totalAmount")).isEqualTo(10000);
        assertThat(payload.getIntValue("discountAmount")).isEqualTo(1000);
        assertThat(payload.getString("cancelReason")).isEqualTo("USER_CANCEL");
        assertThat(payload.getString("closeTime")).isNotBlank();

        // 事件必须在状态（订单 + 明细）更新之后才写，避免"状态没落库却先发事件"
        InOrder inOrder = inOrder(detailService, outboxWriter);
        inOrder.verify(detailService).updateStatusByOrderId(ORDER_ID, OrderStatus.CLOSED.getValue());
        inOrder.verify(outboxWriter).append(eq("order"), eq(String.valueOf(ORDER_ID)),
                eq("trade.order.closed"), anyString());
    }

    @Test
    void timeoutCancelAppendsTimeoutEventEvenWithoutLoginContext() {
        // 延迟队列在 MQ 消费线程触发超时取消，该线程没有登录态
        UserContext.removeUser();
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());
        when(orderMapper.update(any(), any())).thenReturn(1);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.TIME_OUT);

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(
                eq("order"),
                eq(String.valueOf(ORDER_ID)),
                eq("trade.order.timeout"),
                payloadCaptor.capture());

        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("orderId")).isEqualTo(ORDER_ID);
        assertThat(payload.getString("bizOrderNo")).isEqualTo(String.valueOf(ORDER_ID));
        assertThat(payload.getLongValue("userId")).isEqualTo(USER_ID);
        assertThat(payload.getIntValue("finalAmount")).isEqualTo(9000);
        assertThat(payload.getString("cancelReason")).isEqualTo("TIME_OUT");
    }

    @Test
    void alreadyClosedOrderDoesNotAppendDuplicateEvent() {
        UserContext.setUser(USER_ID);
        Order order = pendingOrder();
        order.setStatus(OrderStatus.CLOSED.getValue());
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL);

        verifyNoInteractions(outboxWriter);
    }

    @Test
    void concurrentCloseLosingRaceDoesNotAppendEvent() {
        UserContext.setUser(USER_ID);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());
        // 带 status=待支付 条件的更新没抢到，说明并发下已被别的线程关闭
        when(orderMapper.update(any(), any())).thenReturn(0);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL);

        verifyNoInteractions(outboxWriter);
    }

    @Test
    void userCancelByAnotherUserIsRejectedAndAppendsNothing() {
        UserContext.setUser(2002L);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());

        assertThatThrownBy(() -> orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL))
                .isInstanceOf(BadRequestException.class);

        verify(outboxWriter, never()).append(anyString(), anyString(), anyString(), anyString());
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
}
