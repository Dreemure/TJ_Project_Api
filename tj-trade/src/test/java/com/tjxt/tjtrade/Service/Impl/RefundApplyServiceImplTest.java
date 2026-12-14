package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Entity.RefundApply;
import com.tjxt.tjtrade.Enums.RefundStatus;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Mapper.RefundApplyMapper;
import com.tjxt.tjtrade.Model.Dto.ApproveFormDTO;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 退款成功事件走事务性 outbox 的单元测试。
 * <p>只 mock 数据库与 outbox 写入端，不连 MQ/DB：验证退款状态迁移成功后写入
 * {@code order.refund}（聚合类型 order、聚合 id 为 orderId、payload 是 OrderBasicDTO JSON），
 * 事件在状态落库之后才 append；重复成功回调会再 append 一条；类里已不存在 StreamMqHelper 依赖。</p>
 */
class RefundApplyServiceImplTest {

    private static final long REFUND_ID = 7001L;
    private static final long ORDER_ID = 9001L;
    private static final long USER_ID = 1001L;
    private static final long DETAIL_ID = 5001L;
    private static final long COURSE_ID = 301L;
    private static final long APPROVER_ID = 999L;

    private static final String STREAM_MQ_HELPER =
            "com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper";

    /**
     * MyBatis-Plus 的 lambda 列缓存由 {@code TableInfoHelper.initTableInfo} 初始化；
     * 单跑本测试类时没有 MyBatis 上下文，需显式初始化，不能依赖别的测试类先跑（与
     * {@code MyBatisAutoFillRegistrationTest} 的初始化方式一致）。
     */
    private static final MapperBuilderAssistant ASSISTANT =
            new MapperBuilderAssistant(new MybatisConfiguration(), "");

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(ASSISTANT, RefundApply.class);
    }

    private final RefundApplyMapper refundApplyMapper = mock(RefundApplyMapper.class);
    private final IOrderDetailService detailService = mock(IOrderDetailService.class);
    private final ThreadPoolTaskExecutor refundExecutor = mock(ThreadPoolTaskExecutor.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final MessageGrpcClient messageClient = mock(MessageGrpcClient.class);

    private final RefundApplyServiceImpl refundApplyService = newServiceImpl();

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        UserContext.removeUser();
    }

    private RefundApplyServiceImpl newServiceImpl() {
        // 其余依赖（用户/支付 gRPC 客户端、角色缓存）在退款审批与退款结果处理链路上不会被用到
        RefundApplyServiceImpl service = new RefundApplyServiceImpl(
                mock(OrderMapper.class), detailService, null, null, null, refundExecutor, outboxWriter, messageClient);
        ReflectionTestUtils.setField(service, "baseMapper", refundApplyMapper);
        return service;
    }

    @Test
    void successTransitionAppendsRefundEventAfterStatusUpdate() {
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.AGREE));
        when(refundApplyMapper.update(any(), any())).thenReturn(1);
        when(detailService.getById(DETAIL_ID)).thenReturn(orderDetail());

        refundApplyService.handleRefundResult(successResult());

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(
                eq("order"),
                eq(String.valueOf(ORDER_ID)),
                eq("order.refund"),
                payloadCaptor.capture());

        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getLongValue("orderId")).isEqualTo(ORDER_ID);
        assertThat(payload.getLongValue("userId")).isEqualTo(USER_ID);
        assertThat(payload.getList("courseIds", Long.class)).containsExactly(COURSE_ID);

        // 事件必须在退款状态（申请 + 明细）落库之后才写，避免"状态没落库却先发事件"
        InOrder inOrder = inOrder(refundApplyMapper, detailService, outboxWriter);
        inOrder.verify(refundApplyMapper).update(any(), any());
        inOrder.verify(detailService).updateRefundStatusById(DETAIL_ID, RefundStatus.SUCCESS.getValue());
        inOrder.verify(outboxWriter).append(eq("order"), eq(String.valueOf(ORDER_ID)),
                eq("order.refund"), anyString());

        // 退款到账站内通知
        verify(messageClient).createInboxNoticeAsync(
                eq(USER_ID),
                eq(InboxNoticeType.SYSTEM),
                eq("退款已到账"),
                eq("你的订单退款已成功原路退回，点击查看详情"),
                eq(ORDER_ID),
                eq(InboxJumpType.ORDER),
                eq(null));
    }

    @Test
    void duplicateSuccessCallbackAppendsAnotherEvent() {
        // 退款状态已是成功：状态迁移不生效，但允许再 append 一条（至少一次投递 + 消费端幂等）
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.SUCCESS));
        when(refundApplyMapper.update(any(), any())).thenReturn(0);
        when(detailService.getById(DETAIL_ID)).thenReturn(orderDetail());

        refundApplyService.handleRefundResult(successResult());

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(
                eq("order"),
                eq(String.valueOf(ORDER_ID)),
                eq("order.refund"),
                payloadCaptor.capture());
        assertThat(JSON.parseObject(payloadCaptor.getValue()).getLongValue("orderId"))
                .isEqualTo(ORDER_ID);
        // 重复回调不得重复改明细状态，也不重复发送退款到账通知
        verify(detailService, never()).updateRefundStatusById(any(), anyInt());
        verifyNoInteractions(messageClient);
    }

    @Test
    void duplicateFailedCallbackAppendsNothing() {
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.FAILED));
        when(refundApplyMapper.update(any(), any())).thenReturn(0);

        refundApplyService.handleRefundResult(failedResult());

        verifyNoInteractions(outboxWriter);
    }

    @Test
    void failedTransitionAppendsNoRefundEvent() {
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.AGREE));
        when(refundApplyMapper.update(any(), any())).thenReturn(1);

        refundApplyService.handleRefundResult(failedResult());

        verifyNoInteractions(outboxWriter);
        verify(detailService).updateRefundStatusById(DETAIL_ID, RefundStatus.FAILED.getValue());
        verifyNoInteractions(messageClient);
    }

    @Test
    void lostTransitionRaceAppendsNothing() {
        // 并发下状态已被别的线程推进（条件更新 0 行）：不能补发成功事件
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.AGREE));
        when(refundApplyMapper.update(any(), any())).thenReturn(0);

        refundApplyService.handleRefundResult(successResult());

        verifyNoInteractions(outboxWriter);
    }

    @Test
    void missingOrderDetailAppendsNothing() {
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.AGREE));
        when(refundApplyMapper.update(any(), any())).thenReturn(1);
        when(detailService.getById(DETAIL_ID)).thenReturn(null);

        refundApplyService.handleRefundResult(successResult());

        verifyNoInteractions(outboxWriter);
        verifyNoInteractions(messageClient);
    }

    @Test
    void approveAgreeNotifiesStudentAfterCommitAndTriggersAsyncRefund() {
        UserContext.setUser(APPROVER_ID);
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.UN_APPROVE));
        when(refundApplyMapper.updateById(any(RefundApply.class))).thenReturn(1);

        ApproveFormDTO form = new ApproveFormDTO();
        form.setId(REFUND_ID);
        form.setApproveType(1);
        form.setApproveOpinion("同意退款");

        TransactionSynchronizationManager.initSynchronization();
        refundApplyService.approveRefundApply(form);

        verify(detailService).updateRefundStatusById(DETAIL_ID, RefundStatus.AGREE.getValue());
        verify(refundExecutor).execute(any(Runnable.class));
        // 事务未提交前不得提前发通知
        verifyNoInteractions(messageClient);

        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.forEach(TransactionSynchronization::afterCommit);

        verify(messageClient).createInboxNoticeAsync(
                eq(USER_ID),
                eq(InboxNoticeType.SYSTEM),
                eq("退款申请已通过审批"),
                eq("你的退款申请已审批通过，正在处理原路退回"),
                eq(ORDER_ID),
                eq(InboxJumpType.ORDER),
                eq(null));
    }

    @Test
    void approveRejectNotifiesStudentAndSkipsAsyncRefund() {
        UserContext.setUser(APPROVER_ID);
        when(refundApplyMapper.selectById(REFUND_ID)).thenReturn(refundApply(RefundStatus.UN_APPROVE));
        when(refundApplyMapper.updateById(any(RefundApply.class))).thenReturn(1);

        ApproveFormDTO form = new ApproveFormDTO();
        form.setId(REFUND_ID);
        form.setApproveType(2);
        form.setApproveOpinion("已超过退款期限");

        refundApplyService.approveRefundApply(form);

        verify(detailService).updateRefundStatusById(DETAIL_ID, RefundStatus.REJECT.getValue());
        verifyNoInteractions(refundExecutor);
        verify(messageClient).createInboxNoticeAsync(
                eq(USER_ID),
                eq(InboxNoticeType.SYSTEM),
                eq("退款申请未通过审批"),
                eq("你的退款申请未通过审批，请查看订单详情了解原因"),
                eq(ORDER_ID),
                eq(InboxJumpType.ORDER),
                eq(null));
    }

    @Test
    void serviceHasNoDirectMqHelperDependency() {
        assertThat(Arrays.stream(RefundApplyServiceImpl.class.getDeclaredFields())
                .map(field -> field.getType().getName()))
                .noneMatch(STREAM_MQ_HELPER::equals);
    }

    private RefundApply refundApply(RefundStatus status) {
        return new RefundApply()
                .setId(REFUND_ID)
                .setOrderId(ORDER_ID)
                .setOrderDetailId(DETAIL_ID)
                .setUserId(USER_ID)
                .setApprover(APPROVER_ID)
                .setRefundAmount(1000)
                .setStatus(status.getValue());
    }

    private OrderDetail orderDetail() {
        OrderDetail detail = new OrderDetail();
        detail.setId(DETAIL_ID);
        detail.setOrderId(ORDER_ID);
        detail.setUserId(USER_ID);
        detail.setCourseId(COURSE_ID);
        return detail;
    }

    private RefundResultDTO successResult() {
        return RefundResultDTO.success()
                .bizRefundOrderId(REFUND_ID)
                .refundChannel("ALIPAY")
                .refundOrderNo(880001L)
                .build();
    }

    private RefundResultDTO failedResult() {
        return RefundResultDTO.failed()
                .bizRefundOrderId(REFUND_ID)
                .refundChannel("ALIPAY")
                .msg("渠道退款失败")
                .build();
    }
}
