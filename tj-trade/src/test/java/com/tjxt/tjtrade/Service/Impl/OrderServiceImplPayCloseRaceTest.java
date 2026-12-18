package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Enums.OrderCancelReason;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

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
 * <p>只 mock 数据库/明细/outbox，不连真实 DB 与 MQ；两个入口各自用「带原状态条件」的
 * 更新抬状态，本类验证两种先后顺序下谁胜出、事件是否重复，以及支付成功事件改为
 * outbox 追加（不再直接发 MQ）后的 payload 与幂等语义。</p>
 */
class OrderServiceImplPayCloseRaceTest {

    /**
     * MyBatis-Plus 的 lambda 列缓存由 {@code TableInfoHelper.initTableInfo} 初始化；单跑本测试类时
     * 没有 MyBatis 上下文，需显式初始化 Order 的元数据，不能依赖别的测试类先跑（CI 的测试类
     * 执行顺序与本地不同，曾出现 can not find lambda cache for this entity [Order]）。
     * 初始化方式与 {@code RefundApplyServiceImplTest} / {@code MyBatisAutoFillRegistrationTest} 一致。
     */
    private static final MapperBuilderAssistant ASSISTANT =
            new MapperBuilderAssistant(new MybatisConfiguration(), "");

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(ASSISTANT, Order.class);
    }

    private static final long ORDER_ID = 9001L;
    private static final long USER_ID = 1001L;
    private static final long COURSE_ID = 301L;
    private static final long PAY_ORDER_NO = 8001L;
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 1, 1, 12, 0);

    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final IOrderDetailService detailService = mock(IOrderDetailService.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        UserContext.removeUser();
        orderService = new OrderServiceImpl(
                null,
                detailService,
                null,
                new TradeProperties(),
                null,
                outboxWriter,
                messageClient);
        ReflectionTestUtils.setField(orderService, "baseMapper", orderMapper);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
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
        // 关闭链路只落两条 outbox：timeout + 支付后补偿（after_close），绝不写 order.pay
        verify(outboxWriter, times(2)).append(anyString(), anyString(), anyString(), anyString());
        verify(outboxWriter, never()).append(anyString(), anyString(), eq("order.pay"), anyString());
        // 取消与回调各尝试一次条件更新，回调那次没有改写任何行
        verify(orderMapper, times(2)).update(any(), any());
        verifyNoInteractions(messageClient);
    }

    @Test
    void payCallbackThenTimeoutCloseRejectsCloseAndAppendsPayEventOnce() {
        // 回调先抢到（更新 1 行）；随后关单在状态判断处发现已支付，直接抛业务异常
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder(), paidOrder());
        when(orderMapper.update(any(), any())).thenReturn(1);
        when(detailService.queryCourseIdsByOrderId(ORDER_ID)).thenReturn(List.of(COURSE_ID));

        orderService.handlePaySuccess(payResult());

        // 支付成功事件改为 outbox 追加（事件类型 = routing key = order.pay）
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq("order"), eq(String.valueOf(ORDER_ID)),
                eq("order.pay"), payloadCaptor.capture());
        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("orderId")).isEqualTo(ORDER_ID);
        assertThat(payload.getLongValue("userId")).isEqualTo(USER_ID);
        assertThat(payload.getList("courseIds", Long.class)).containsExactly(COURSE_ID);
        assertThat(payload.getObject("finishTime", LocalDateTime.class)).isEqualTo(PAID_AT);
        verify(detailService).markDetailSuccessByOrderId(ORDER_ID, "wxpay", PAID_AT);
        verify(detailService, times(1)).queryCourseIdsByOrderId(ORDER_ID);

        assertThatThrownBy(() -> orderService.cancelOrder(ORDER_ID, OrderCancelReason.TIME_OUT))
                .isInstanceOf(BizIllegalException.class)
                .hasMessage(ORDER_ALREADY_FINISH);

        verify(detailService, never()).updateStatusByOrderId(any(), any());
        // 关单被拒，不会再追加 trade.order.timeout；整轮只有支付成功这一条事件
        verify(outboxWriter, times(1)).append(anyString(), anyString(), anyString(), anyString());
        verify(orderMapper, times(1)).update(any(), any());
        verify(messageClient, times(1)).createInboxNoticeAsync(
                eq(USER_ID),
                eq(InboxNoticeType.SYSTEM),
                eq("课程购买成功"),
                eq("你购买的课程已开通，点击查看订单详情"),
                eq(ORDER_ID),
                eq(InboxJumpType.ORDER),
                eq(null));
    }

    @Test
    void duplicatePayCallbackDoesNotWriteAgain() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder(), paidOrder());
        when(orderMapper.update(any(), any())).thenReturn(1, 0);
        when(detailService.queryCourseIdsByOrderId(ORDER_ID)).thenReturn(List.of(COURSE_ID));

        orderService.handlePaySuccess(payResult());
        orderService.handlePaySuccess(payResult());

        // 第二次回调不会再次写订单/明细
        verify(detailService, times(1)).markDetailSuccessByOrderId(ORDER_ID, "wxpay", PAID_AT);
        // 重复回调不再追加 order.pay，避免同一订单重复投递
        verify(outboxWriter, times(1)).append(
                eq("order"), eq(String.valueOf(ORDER_ID)), eq("order.pay"), anyString());
        // 重复回调同样不重复发送站内通知
        verify(messageClient, times(1)).createInboxNoticeAsync(
                eq(USER_ID),
                eq(InboxNoticeType.SYSTEM),
                eq("课程购买成功"),
                eq("你购买的课程已开通，点击查看订单详情"),
                eq(ORDER_ID),
                eq(InboxJumpType.ORDER),
                eq(null));
    }

    @Test
    void paySuccessDefersInboxNoticeUntilAfterCommitWhenTransactionActive() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());
        when(orderMapper.update(any(), any())).thenReturn(1);
        when(detailService.queryCourseIdsByOrderId(ORDER_ID)).thenReturn(List.of(COURSE_ID));

        TransactionSynchronizationManager.initSynchronization();
        orderService.handlePaySuccess(payResult());

        // 事务未提交前不得提前发通知
        verifyNoInteractions(messageClient);

        // 触发事务 afterCommit 后再投递
        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.forEach(TransactionSynchronization::afterCommit);

        verify(messageClient, times(1)).createInboxNoticeAsync(
                eq(USER_ID),
                eq(InboxNoticeType.SYSTEM),
                eq("课程购买成功"),
                eq("你购买的课程已开通，点击查看订单详情"),
                eq(ORDER_ID),
                eq(InboxJumpType.ORDER),
                eq(null));
    }

    @Test
    void paySuccessForClosedOrderWritesCompensationEvent() {
        when(orderMapper.selectById(ORDER_ID)).thenReturn(closedOrder());
        when(orderMapper.update(any(), any())).thenReturn(0);

        orderService.handlePaySuccess(payResult());

        verify(orderMapper, times(1)).update(any(), any());
        verify(detailService, never()).markDetailSuccessByOrderId(any(), anyString(), any());
        verify(detailService, never()).queryCourseIdsByOrderId(any());
        verify(outboxWriter, times(1)).append(
                eq("order"), eq(String.valueOf(ORDER_ID)), eq("trade.pay.after_close"), anyString());
        // 钱到账但订单已关闭：只落补偿事件，不写 order.pay（否则学习服务会凭空开课）
        verify(outboxWriter, never()).append(anyString(), anyString(), eq("order.pay"), anyString());
        verifyNoInteractions(messageClient);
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
