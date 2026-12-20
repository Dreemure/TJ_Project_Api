package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.PromotionGrpcClient;
import com.tjxt.tjmicroservice.Constants.CourseStatus;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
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
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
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
 * 验证订单关闭的本地状态更新、退券和免费报名产生的 Outbox 事件。
 */
class OrderServiceImplOutboxTest {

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

    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final CourseGrpcClient courseClient = mock(CourseGrpcClient.class);
    private final PromotionGrpcClient promotionClient = mock(PromotionGrpcClient.class);
    private final IOrderDetailService detailService = mock(IOrderDetailService.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        UserContext.removeUser();
        orderService = new OrderServiceImpl(
                courseClient,
                detailService,
                null,
                new TradeProperties(),
                promotionClient,
                outboxWriter,
                messageClient);
        ReflectionTestUtils.setField(orderService, "baseMapper", orderMapper);
    }

    @AfterEach
    void tearDown() {
        UserContext.removeUser();
    }

    @Test
    void userCancelClosesOrderAndReturnsCouponWithoutPublishing() {
        UserContext.setUser(USER_ID);
        List<Long> couponIds = List.of(7001L);
        Order order = pendingOrder();
        order.setCouponIds(couponIds);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order);
        when(orderMapper.update(any(), any())).thenReturn(1);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL);

        InOrder inOrder = inOrder(orderMapper, detailService, promotionClient);
        inOrder.verify(orderMapper).update(any(), any());
        inOrder.verify(detailService).updateStatusByOrderId(ORDER_ID, OrderStatus.CLOSED.getValue());
        inOrder.verify(promotionClient).refundCoupon(couponIds);
        verifyNoInteractions(outboxWriter);
    }

    @Test
    void timeoutCancelClosesOrderEvenWithoutLoginContext() {
        // 延迟队列在 MQ 消费线程触发超时取消，该线程没有登录态
        UserContext.removeUser();
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());
        when(orderMapper.update(any(), any())).thenReturn(1);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.TIME_OUT);

        verify(orderMapper).update(any(), any());
        verify(detailService).updateStatusByOrderId(ORDER_ID, OrderStatus.CLOSED.getValue());
        verifyNoInteractions(promotionClient, outboxWriter);
    }

    @Test
    void alreadyClosedOrderSkipsUpdates() {
        UserContext.setUser(USER_ID);
        Order order = pendingOrder();
        order.setStatus(OrderStatus.CLOSED.getValue());
        when(orderMapper.selectById(ORDER_ID)).thenReturn(order);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL);

        verify(orderMapper, never()).update(any(), any());
        verifyNoInteractions(detailService, promotionClient, outboxWriter);
    }

    @Test
    void concurrentCloseLosingRaceLeavesDetailsAndCouponsAlone() {
        UserContext.setUser(USER_ID);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());
        // 带 status=待支付 条件的更新没抢到，说明并发下已被别的线程关闭
        when(orderMapper.update(any(), any())).thenReturn(0);

        orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL);

        verifyNoInteractions(detailService, promotionClient, outboxWriter);
    }

    @Test
    void userCancelByAnotherUserIsRejected() {
        UserContext.setUser(2002L);
        when(orderMapper.selectById(ORDER_ID)).thenReturn(pendingOrder());

        assertThatThrownBy(() -> orderService.cancelOrder(ORDER_ID, OrderCancelReason.USER_CANCEL))
                .isInstanceOf(BadRequestException.class);

        verify(orderMapper, never()).update(any(), any());
        verifyNoInteractions(detailService, promotionClient, outboxWriter);
    }

    @Test
    void enrolledFreeCourseAppendsOrderPayEvent() {
        UserContext.setUser(USER_ID);
        when(courseClient.getSimpleInfoList(List.of(COURSE_ID))).thenReturn(List.of(freeCourse()));
        when(orderMapper.insert(any(Order.class))).thenReturn(1);
        when(detailService.save(any(OrderDetail.class))).thenReturn(true);

        orderService.enrolledFreeCourse(COURSE_ID);

        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper).insert(orderCaptor.capture());
        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq("order"), anyString(), eq("order.pay"), payloadCaptor.capture());

        Order saved = orderCaptor.getValue();
        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("orderId")).isEqualTo(saved.getId());
        assertThat(payload.getLongValue("userId")).isEqualTo(USER_ID);
        assertThat(payload.getList("courseIds", Long.class)).containsExactly(COURSE_ID);
        assertThat(payload.getObject("finishTime", LocalDateTime.class))
                .isEqualTo(saved.getFinishTime());
        assertThat(payload.getObject("finishTime", LocalDateTime.class)).isNotNull();

        // 事件必须落在订单与明细之后，保证"状态没落库就不会先发事件"
        InOrder inOrder = inOrder(detailService, outboxWriter);
        inOrder.verify(detailService).save(any(OrderDetail.class));
        inOrder.verify(outboxWriter).append(eq("order"), anyString(), eq("order.pay"), anyString());
    }

    private CourseSimpleInfoDTO freeCourse() {
        CourseSimpleInfoDTO course = new CourseSimpleInfoDTO();
        course.setId(COURSE_ID);
        course.setName("免费体验课");
        course.setPrice(0);
        course.setStatus(CourseStatus.SHELF.getValue());
        course.setFree(true);
        course.setValidDuration(12);
        return course;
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
