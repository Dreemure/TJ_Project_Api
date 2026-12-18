package com.tjxt.tjtrade.Service.Impl;

import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.PromotionGrpcClient;
import com.tjxt.tjmicroservice.Constants.CourseStatus;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Model.Dto.PlaceOrderDTO;
import com.tjxt.tjtrade.Model.Vo.PlaceOrderResultVO;
import com.tjxt.tjtrade.Service.ICartService;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_NOT_EXISTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 下单（placeOrder）HTTP 接口的幂等测试。
 * <p>幂等键 = 客户端 requestId（唯一索引 uk_order_user_request）+ 预下单 orderId（主键）。
 * 覆盖：同请求号重试直接返回原单不重复落库；旧客户端只带 orderId 也命中原单；
 * 并发撞唯一键后回读先到的那一单；他人的订单号按「订单不存在」拒绝；首次下单照常落库并写入 requestId。</p>
 * <p>只 mock 数据库 / gRPC / 明细，不连真实 DB 与 MQ。</p>
 */
class OrderServiceImplPlaceOrderIdempotencyTest {

    private static final long USER_ID = 1001L;
    private static final long ORDER_ID = 9001L;
    private static final long COURSE_ID = 301L;
    private static final LocalDateTime CREATED_AT = LocalDateTime.of(2026, 12, 18, 10, 0);

    private final OrderMapper orderMapper = mock(OrderMapper.class);
    private final CourseGrpcClient courseClient = mock(CourseGrpcClient.class);
    private final IOrderDetailService detailService = mock(IOrderDetailService.class);
    private final ICartService cartService = mock(ICartService.class);
    private final PromotionGrpcClient promotionClient = mock(PromotionGrpcClient.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

    private OrderServiceImpl orderService;

    @BeforeEach
    void setUp() {
        UserContext.removeUser();
        UserContext.setUser(USER_ID);
        orderService = new OrderServiceImpl(
                courseClient,
                detailService,
                cartService,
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
    void retryWithSameRequestIdReturnsExistingOrderWithoutWritingAgain() {
        Order existing = existingOrder(USER_ID, OrderStatus.NO_PAY.getValue(), 800);
        existing.setRequestId("req-1");
        when(orderMapper.selectByRequestId(USER_ID, "req-1")).thenReturn(existing);

        PlaceOrderResultVO result = orderService.placeOrder(dto("req-1"));

        assertThat(result.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(result.getPayAmount()).isEqualTo(800);
        assertThat(result.getStatus()).isEqualTo(OrderStatus.NO_PAY.getValue());
        // 回放结果的超时时间按原单创建时间算（与 queryOrderStatus 口径一致），不是「现在 + TTL」
        assertThat(result.getPayOutTime()).isEqualTo(CREATED_AT.plusMinutes(new TradeProperties().getPayOrderTTLMinutes()));
        // 没有重复下单：不写订单 / 明细、不删购物车、不碰课程与促销
        verify(orderMapper, never()).insert(any(Order.class));
        verifyNoInteractions(detailService, cartService, courseClient, promotionClient);
    }

    @Test
    void retryWithSamePreIssuedOrderIdHitsExistingOrderEvenWithoutRequestId() {
        Order existing = existingOrder(USER_ID, OrderStatus.NO_PAY.getValue(), 800);
        when(orderMapper.getById(ORDER_ID)).thenReturn(existing);

        PlaceOrderResultVO result = orderService.placeOrder(dto(null));

        assertThat(result.getOrderId()).isEqualTo(ORDER_ID);
        verify(orderMapper, never()).insert(any(Order.class));
        verifyNoInteractions(detailService, cartService, courseClient, promotionClient);
        // 没传请求号就不按请求号查（不会拿 null 去匹配唯一索引）
        verify(orderMapper, never()).selectByRequestId(any(), any());
    }

    @Test
    void firstPlaceOrderPersistsRequestIdAndWritesOrder() {
        when(courseClient.getSimpleInfoList(anyList())).thenReturn(List.of(course()));
        when(orderMapper.insert(any(Order.class))).thenReturn(1);
        when(detailService.save(any(OrderDetail.class))).thenReturn(true);

        PlaceOrderResultVO result = orderService.placeOrder(dto("req-new"));

        assertThat(result.getOrderId()).isEqualTo(ORDER_ID);
        assertThat(result.getPayAmount()).isEqualTo(1000);
        assertThat(result.getStatus()).isEqualTo(OrderStatus.NO_PAY.getValue());
        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper).insert(orderCaptor.capture());
        assertThat(orderCaptor.getValue().getRequestId()).isEqualTo("req-new");
        assertThat(orderCaptor.getValue().getUserId()).isEqualTo(USER_ID);
        verify(detailService).save(any(OrderDetail.class));
        verify(cartService).deleteCartByUserAndCourseIds(eq(USER_ID), eq(List.of(COURSE_ID)));
    }

    @Test
    void concurrentRetryHitsUniqueKeyThenReturnsTheWinningOrder() {
        Order winner = existingOrder(USER_ID, OrderStatus.NO_PAY.getValue(), 1000);
        winner.setRequestId("req-race");
        when(courseClient.getSimpleInfoList(anyList())).thenReturn(List.of(course()));
        when(orderMapper.selectByRequestId(USER_ID, "req-race")).thenReturn(null);
        when(orderMapper.insert(any(Order.class))).thenThrow(new DuplicateKeyException("uk_order_user_request"));
        // 并发冲突后走当前读（FOR UPDATE）拿到先到的那张订单
        when(orderMapper.selectByRequestIdForUpdate(USER_ID, "req-race")).thenReturn(winner);

        PlaceOrderResultVO result = orderService.placeOrder(dto("req-race"));

        assertThat(result.getOrderId()).isEqualTo(ORDER_ID);
        verify(orderMapper).selectByRequestIdForUpdate(USER_ID, "req-race");
        verify(detailService, never()).save(any(OrderDetail.class));
        verifyNoInteractions(cartService);
    }

    @Test
    void orderOfAnotherUserWithSameOrderIdIsRejectedAsNotExists() {
        Order others = existingOrder(2002L, OrderStatus.NO_PAY.getValue(), 800);
        when(orderMapper.getById(ORDER_ID)).thenReturn(others);

        assertThatThrownBy(() -> orderService.placeOrder(dto(null)))
                .isInstanceOf(BizIllegalException.class)
                .hasMessage(ORDER_NOT_EXISTS);
        verify(orderMapper, never()).insert(any(Order.class));
        verifyNoInteractions(detailService, cartService, courseClient);
    }

    @Test
    void requestIdIsTrimmedBeforePersisting() {
        when(courseClient.getSimpleInfoList(anyList())).thenReturn(List.of(course()));
        when(orderMapper.insert(any(Order.class))).thenReturn(1);
        when(detailService.save(any(OrderDetail.class))).thenReturn(true);

        orderService.placeOrder(dto("  req-trim  "));

        ArgumentCaptor<Order> orderCaptor = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper).insert(orderCaptor.capture());
        assertThat(orderCaptor.getValue().getRequestId()).isEqualTo("req-trim");
        verify(orderMapper).selectByRequestId(USER_ID, "req-trim");
    }

    private static PlaceOrderDTO dto(String requestId) {
        PlaceOrderDTO dto = new PlaceOrderDTO();
        dto.setCourseIds(List.of(COURSE_ID));
        dto.setOrderId(ORDER_ID);
        dto.setRequestId(requestId);
        return dto;
    }

    private static CourseSimpleInfoDTO course() {
        CourseSimpleInfoDTO course = new CourseSimpleInfoDTO();
        course.setId(COURSE_ID);
        course.setName("Java 入门");
        course.setPrice(1000);
        course.setStatus(CourseStatus.SHELF.getValue());
        return course;
    }

    private static Order existingOrder(long userId, int status, int realAmount) {
        Order order = new Order();
        order.setId(ORDER_ID);
        order.setUserId(userId);
        order.setStatus(status);
        order.setRealAmount(realAmount);
        order.setTotalAmount(realAmount);
        order.setCreateTime(CREATED_AT);
        return order;
    }
}
