package com.tjxt.payservice.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.tjxt.paydomain.Constants.PayErrorInfo;
import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Mapper.RefundOrderMapper;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Third.IPayService;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.RefundResponse;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import org.apache.ibatis.mapping.Environment;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 重复退款提交的幂等单元测试（H2 内存库承载退款单，渠道与 outbox 均为 mock）。
 * <p>同一 bizRefundOrderNo 第二次提交时：已成功 → 业务异常且不再调渠道；退款中 → 直接返回
 * 「退款执行中」；未提交 → 复用同一退款单号重新提交，渠道侧靠 out_refund_no 幂等。</p>
 */
class RefundOrderServiceImplIdempotencyTest {

    private static final long PAY_ORDER_ID = 1001L;
    private static final long PAY_ORDER_NO = 9001L;
    private static final long BIZ_ORDER_NO = 5001L;
    private static final long BIZ_REFUND_ORDER_NO = 3001L;
    private static final long REFUND_ORDER_ID = 2001L;
    private static final long REFUND_ORDER_NO = 8001L;
    private static final long USER_ID = 77L;
    private static final int TOTAL_AMOUNT = 500;

    private final IPayService channel = mock(IPayService.class);
    private final StreamMqHelper mqHelper = mock(StreamMqHelper.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final IPayOrderService payOrderService = mock(IPayOrderService.class);

    private JdbcTemplate jdbc;
    private RefundOrderServiceImpl refundOrderService;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                CREATE TABLE refund_order (
                  id BIGINT PRIMARY KEY, biz_order_no BIGINT, biz_refund_order_no BIGINT, pay_order_no BIGINT,
                  refund_order_no BIGINT, refund_amount INT, total_amount INT, is_split BOOLEAN,
                  pay_channel_code VARCHAR(30), result_code VARCHAR(20), result_msg VARCHAR(50),
                  status INT, refund_channel VARCHAR(30), notify_failed_times INT, notify_status INT,
                  create_time TIMESTAMP, update_time TIMESTAMP, creater BIGINT, updater BIGINT,
                  deleted INT DEFAULT 0
                )
                """);

        MybatisConfiguration config = new MybatisConfiguration(
                new Environment("test", new SpringManagedTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(RefundOrderMapper.class);
        var factory = new MybatisSqlSessionFactoryBuilder().build(config);
        var sessionTemplate = new SqlSessionTemplate(factory);
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);

        refundOrderService = new RefundOrderServiceImpl(payOrderService, mqHelper, outboxWriter, transactionManager);
        ReflectionTestUtils.setField(refundOrderService, "baseMapper", sessionTemplate.getMapper(RefundOrderMapper.class));
        ReflectionTestUtils.setField(refundOrderService, "payServiceChannels", Map.of("test-channel", channel));

        when(payOrderService.queryByBizOrderNo(BIZ_ORDER_NO)).thenReturn(paidOrder());
        when(payOrderService.queryByPayOrderNo(PAY_ORDER_NO)).thenReturn(new PayOrder().setBizUserId(USER_ID));
    }

    @Test
    void duplicateSubmitAfterSuccessIsRejectedAndChannelCalledOnce() {
        when(channel.refundOrder(anyString(), anyString(), anyInt(), anyInt())).thenReturn(successResponse(300));
        RefundApplyDTO apply = applyDTO(300);

        RefundResultDTO first = refundOrderService.applyRefund(apply);

        assertThat(first.getStatus()).isEqualTo(RefundResultDTO.SUCCESS);
        assertThat(first.getBizRefundOrderId()).isEqualTo(BIZ_REFUND_ORDER_NO);
        assertThat(first.getRefundOrderNo()).isNotNull();

        var aggregateIdCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        var payloadCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(outboxWriter, times(1)).append(eq("payment"), aggregateIdCaptor.capture(),
                eq("pay.refund.success"), payloadCaptor.capture());
        JSONObject payload = JSON.parseObject(payloadCaptor.getValue());
        assertThat(payload.getIntValue("amount")).isEqualTo(300);
        assertThat(payload.getLongValue("userId")).isEqualTo(USER_ID);
        assertThat(payload.getString("refundOrderNo")).isEqualTo(String.valueOf(first.getRefundOrderNo()));
        assertThat(aggregateIdCaptor.getValue()).isNotBlank();

        // 同一退款单再次提交：已成功，直接拒绝，不产生第二次渠道调用/事件
        assertThatThrownBy(() -> refundOrderService.applyRefund(apply))
                .isInstanceOf(BizIllegalException.class)
                .hasMessage(PayErrorInfo.REPEAT_REFUND_ORDER);

        verify(channel, times(1)).refundOrder(anyString(), anyString(), anyInt(), anyInt());
        verify(outboxWriter, times(1)).append(anyString(), anyString(), anyString(), anyString());
        assertThat(countRefundOrders()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM refund_order", Integer.class))
                .isEqualTo(RefundStatus.SUCCESS.getValue());
    }

    @Test
    void duplicateSubmitWhileRefundInProgressReturnsRunningWithoutChannelCall() {
        insertRefundOrder(RefundStatus.UN_KNOWN.getValue(), 300, REFUND_ORDER_NO);

        RefundResultDTO result = refundOrderService.applyRefund(applyDTO(300));

        assertThat(result.getStatus()).isEqualTo(RefundResultDTO.RUNNING);
        assertThat(result.getMsg()).isEqualTo("退款执行中");
        verify(channel, never()).refundOrder(anyString(), anyString(), anyInt(), anyInt());
        verifyNoInteractions(outboxWriter);
        assertThat(countRefundOrders()).isEqualTo(1);
    }

    @Test
    void uncommittedRefundResubmitReusesSameRefundOrderNo() {
        // 首次提交只落单、渠道调用未完成；再次提交允许修正金额并复用同一 out_refund_no
        insertRefundOrder(RefundStatus.NOT_COMMIT.getValue(), 100, REFUND_ORDER_NO);
        when(channel.refundOrder("9001", "8001", 300, 500)).thenReturn(successResponse(300));

        RefundResultDTO result = refundOrderService.applyRefund(applyDTO(300));

        assertThat(result.getStatus()).isEqualTo(RefundResultDTO.SUCCESS);
        assertThat(result.getRefundOrderNo()).isEqualTo(REFUND_ORDER_NO);
        verify(channel, times(1)).refundOrder("9001", "8001", 300, 500);
        verify(outboxWriter, times(1)).append(anyString(), anyString(), anyString(), anyString());
        assertThat(countRefundOrders()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT refund_order_no FROM refund_order", Long.class))
                .isEqualTo(REFUND_ORDER_NO);
        assertThat(jdbc.queryForObject("SELECT refund_amount FROM refund_order", Integer.class))
                .isEqualTo(300);
        assertThat(jdbc.queryForObject("SELECT status FROM refund_order", Integer.class))
                .isEqualTo(RefundStatus.SUCCESS.getValue());
    }

    private RefundApplyDTO applyDTO(int refundAmount) {
        return RefundApplyDTO.builder()
                .bizOrderNo(BIZ_ORDER_NO)
                .bizRefundOrderNo(BIZ_REFUND_ORDER_NO)
                .refundAmount(refundAmount)
                .build();
    }

    private PayOrder paidOrder() {
        return new PayOrder()
                .setId(PAY_ORDER_ID)
                .setPayOrderNo(PAY_ORDER_NO)
                .setAmount(TOTAL_AMOUNT)
                .setPayChannelCode("test-channel")
                .setStatus(PayStatus.TRADE_SUCCESS.getValue());
    }

    private RefundResponse successResponse(int amount) {
        return RefundResponse.builder()
                .success(true)
                .status(RefundStatus.SUCCESS.getValue())
                .amount(amount)
                .channel("ORIGINAL")
                .build();
    }

    private void insertRefundOrder(int status, int refundAmount, long refundOrderNo) {
        jdbc.update("""
                INSERT INTO refund_order (id, biz_order_no, biz_refund_order_no, pay_order_no, refund_order_no,
                                          refund_amount, total_amount, is_split, pay_channel_code, status,
                                          notify_failed_times, notify_status, deleted)
                VALUES (?, ?, ?, ?, ?, ?, ?, FALSE, 'test-channel', ?, 0, 0, 0)
                """, REFUND_ORDER_ID, BIZ_ORDER_NO, BIZ_REFUND_ORDER_NO, PAY_ORDER_NO, refundOrderNo,
                refundAmount, TOTAL_AMOUNT, status);
    }

    private int countRefundOrders() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM refund_order", Integer.class);
        return count == null ? 0 : count;
    }
}
