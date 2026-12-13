package com.tjxt.payservice.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Enums.NotifyStatus;
import com.tjxt.payservice.Mapper.PayOrderMapper;
import com.tjxt.payservice.Mapper.RefundOrderMapper;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Third.IPayService;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.PayStatusResponse;
import com.tjxt.payservice.Third.Model.RefundResponse;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import org.apache.ibatis.mapping.Environment;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mybatis.spring.transaction.SpringManagedTransactionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * outbox 接入单元测试：mock {@link OutboxWriter}，H2 内存库仅用于承载支付单/退款单实体，
 * 验证支付成功、退款状态变更事件发生在 DB 写之后，且聚合 id / 事件类型 / payload 关键字段正确、
 * payload 是消费端 DTO 的 JSON。
 * <p>不连接真实 MySQL / RabbitMQ，也不再有直接发 MQ 的入口可验证（{@code StreamMqHelper} 已从
 * 三个 Service 的依赖里移除，outbox 是唯一投递通道）。</p>
 */
class PayOutboxEventTest {

    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 1, 1, 12, 0);
    private static final long PAY_ORDER_ID = 1001L;
    private static final long REFUND_ORDER_ID = 2001L;

    private final IPayService channel = mock(IPayService.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private final IPayOrderService payOrderServicePort = mock(IPayOrderService.class);

    private JdbcTemplate jdbc;
    private PayOrderServiceImpl payOrderService;
    private RefundOrderServiceImpl refundOrderService;

    @BeforeEach
    void setUp() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                CREATE TABLE pay_order (
                  id BIGINT PRIMARY KEY, biz_order_no BIGINT, pay_order_no BIGINT, biz_user_id BIGINT,
                  pay_channel_code VARCHAR(30), amount INT, pay_type INT, status INT, expand_json VARCHAR(1024),
                  notify_url VARCHAR(255), notify_times INT, notify_status INT, result_code VARCHAR(20),
                  result_msg VARCHAR(50), pay_success_time TIMESTAMP, pay_over_time TIMESTAMP,
                  qr_code_url VARCHAR(255), create_time TIMESTAMP, update_time TIMESTAMP, creater BIGINT,
                  updater BIGINT, deleted INT DEFAULT 0
                )
                """);
        jdbc.execute("""
                CREATE TABLE refund_order (
                  id BIGINT PRIMARY KEY, biz_order_no BIGINT, biz_refund_order_no BIGINT, pay_order_no BIGINT,
                  refund_order_no BIGINT, refund_amount INT, total_amount INT, is_split INT,
                  pay_channel_code VARCHAR(30), result_code VARCHAR(20), result_msg VARCHAR(50),
                  status INT, refund_channel VARCHAR(30), notify_failed_times INT, notify_status INT,
                  create_time TIMESTAMP, update_time TIMESTAMP, creater BIGINT, updater BIGINT,
                  deleted INT DEFAULT 0
                )
                """);
        jdbc.update("""
                INSERT INTO pay_order (id, biz_order_no, pay_order_no, biz_user_id, pay_channel_code, amount,
                                       status, notify_status, pay_over_time)
                VALUES (?, 5001, 9001, 77, 'test-channel', 500, ?, ?, DATEADD('HOUR', 1, CURRENT_TIMESTAMP))
                """, PAY_ORDER_ID, PayStatus.WAIT_BUYER_PAY.getValue(), NotifyStatus.UN_CALL.getValue());
        jdbc.update("""
                INSERT INTO refund_order (id, biz_order_no, biz_refund_order_no, pay_order_no, refund_order_no,
                                          refund_amount, total_amount, is_split, pay_channel_code, status,
                                          notify_failed_times, notify_status)
                VALUES (?, 5001, 3001, 9001, 8001, 300, 500, 0, 'test-channel', ?, 0, 0)
                """, REFUND_ORDER_ID, RefundStatus.UN_KNOWN.getValue());

        MybatisConfiguration config = new MybatisConfiguration(
                new Environment("test", new SpringManagedTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(PayOrderMapper.class);
        config.addMapper(RefundOrderMapper.class);
        var factory = new MybatisSqlSessionFactoryBuilder().build(config);
        var sessionTemplate = new SqlSessionTemplate(factory);
        DataSourceTransactionManager transactionManager = new DataSourceTransactionManager(dataSource);

        payOrderService = new PayOrderServiceImpl(outboxWriter, transactionManager);
        refundOrderService = new RefundOrderServiceImpl(payOrderServicePort, outboxWriter, transactionManager);
        ReflectionTestUtils.setField(payOrderService, "baseMapper", sessionTemplate.getMapper(PayOrderMapper.class));
        ReflectionTestUtils.setField(payOrderService, "payServiceChannels", Map.of("test-channel", channel));
        ReflectionTestUtils.setField(refundOrderService, "baseMapper", sessionTemplate.getMapper(RefundOrderMapper.class));
        ReflectionTestUtils.setField(refundOrderService, "payServiceChannels", Map.of("test-channel", channel));
    }

    @Test
    void paySuccessCallbackAppendsOutboxEventAfterDbWrite() {
        assertTrue(payOrderService.markPayOrderSuccess(PAY_ORDER_ID, PAID_AT));

        JSONObject payload = capturePayload("payment", String.valueOf(PAY_ORDER_ID), "pay.success");
        // payload 是消费端 PayResultDTO 的 JSON
        assertEquals(PayResultDTO.SUCCESS, payload.getIntValue("status"));
        assertEquals(5001L, payload.getLongValue("bizOrderId"));
        assertEquals(9001L, payload.getLongValue("payOrderNo"));
        assertEquals("test-channel", payload.getString("payChannel"));
        assertEquals(PAID_AT, payload.getObject("successTime", LocalDateTime.class));
        // 不含敏感字段
        assertFalse(payload.containsKey("phone"));
        assertFalse(payload.containsKey("password"));

        // 重复回调（乐观锁更新 0 行）不能再追加事件
        assertFalse(payOrderService.markPayOrderSuccess(PAY_ORDER_ID, PAID_AT));
        verify(outboxWriter, times(1)).append(any(), any(), any(), any());
    }

    @Test
    void payReconciliationAppendsOutboxEventOnlyOnce() {
        var snapshot = payOrderService.getById(PAY_ORDER_ID);
        when(channel.queryPayOrderStatus("9001")).thenReturn(PayStatusResponse.builder()
                .success(true)
                .payStatus(PayStatus.TRADE_SUCCESS.getValue())
                .successTime(PAID_AT)
                .build());

        payOrderService.checkPayOrder(snapshot);

        JSONObject payload = capturePayload("payment", String.valueOf(PAY_ORDER_ID), "pay.success");
        assertEquals(PayResultDTO.SUCCESS, payload.getIntValue("status"));
        assertEquals(PAID_AT, payload.getObject("successTime", LocalDateTime.class));
        assertEquals(PayStatus.TRADE_SUCCESS.getValue(), payOrderService.getById(PAY_ORDER_ID).getStatus());
        // 对账成功：事件只在 updatePayStatus2DB 的事务里追加一次，随后只标记通知完成
        assertEquals(NotifyStatus.SUCCESS.getValue(), payOrderService.getById(PAY_ORDER_ID).getNotifyStatus());
        verify(outboxWriter, times(1)).append(any(), any(), any(), any());
    }

    @Test
    void payRetryNotifyAppendsEventAndMarksNotified() {
        assertTrue(payOrderService.markPayOrderSuccess(PAY_ORDER_ID, PAID_AT));
        // 模拟上次只写了事件、没来得及标记「已通知」
        reset(outboxWriter);

        payOrderService.retryNotify(payOrderService.getById(PAY_ORDER_ID));

        JSONObject payload = capturePayload("payment", String.valueOf(PAY_ORDER_ID), "pay.success");
        assertEquals(PayResultDTO.SUCCESS, payload.getIntValue("status"));
        assertEquals(9001L, payload.getLongValue("payOrderNo"));
        assertEquals(NotifyStatus.SUCCESS.getValue(), payOrderService.getById(PAY_ORDER_ID).getNotifyStatus());
    }

    @Test
    void refundNotifySuccessAppendsOutboxEvent() {
        var refundOrder = refundOrderService.getById(REFUND_ORDER_ID);

        assertTrue(refundOrderService.markRefundStatusFromNotify(refundOrder, RefundStatus.SUCCESS, "ORIGINAL"));

        JSONObject payload = capturePayload("payment", String.valueOf(REFUND_ORDER_ID), "pay.refund.success");
        // payload 是消费端 RefundResultDTO 的 JSON
        assertEquals(RefundResultDTO.SUCCESS, payload.getIntValue("status"));
        assertEquals(5001L, payload.getLongValue("bizPayOrderId"));
        assertEquals(3001L, payload.getLongValue("bizRefundOrderId"));
        assertEquals(8001L, payload.getLongValue("refundOrderNo"));
        assertEquals("ORIGINAL", payload.getString("refundChannel"));
        assertEquals("test-channel", payload.getString("payChannel"));
        assertFalse(payload.containsKey("phone"));
        assertFalse(payload.containsKey("password"));
        assertEquals(RefundStatus.SUCCESS.getValue(), refundOrderService.getById(REFUND_ORDER_ID).getStatus());

        // 旧状态已被消费，重复通知（乐观锁失败）不能再追加事件
        assertFalse(refundOrderService.markRefundStatusFromNotify(refundOrder, RefundStatus.SUCCESS, "ORIGINAL"));
        verify(outboxWriter, times(1)).append(any(), any(), any(), any());
    }

    @Test
    void refundFailureNotifyAppendsFailedEvent() {
        var refundOrder = refundOrderService.getById(REFUND_ORDER_ID);

        // 退款失败同样要通知业务端（老逻辑直发 MQ，现在走 outbox）
        assertTrue(refundOrderService.markRefundStatusFromNotify(refundOrder, RefundStatus.FAILED, null));

        JSONObject payload = capturePayload("payment", String.valueOf(REFUND_ORDER_ID), "pay.refund.success");
        assertEquals(RefundResultDTO.FAILED, payload.getIntValue("status"));
        assertEquals(8001L, payload.getLongValue("refundOrderNo"));
        assertEquals(RefundStatus.FAILED.getValue(), refundOrderService.getById(REFUND_ORDER_ID).getStatus());
    }

    @Test
    void refundQuerySuccessAppendsOutboxEventInTransaction() {
        when(channel.queryRefundStatus("9001", "8001")).thenReturn(RefundResponse.builder()
                .success(true)
                .status(RefundStatus.SUCCESS.getValue())
                .amount(300)
                .channel("ORIGINAL")
                .build());

        refundOrderService.queryRefundResult(3001L);

        JSONObject payload = capturePayload("payment", String.valueOf(REFUND_ORDER_ID), "pay.refund.success");
        assertEquals(RefundResultDTO.SUCCESS, payload.getIntValue("status"));
        assertEquals(3001L, payload.getLongValue("bizRefundOrderId"));
        // 事务提交后状态必须落库（证明更新与事件在同一事务内成功提交）
        assertEquals(RefundStatus.SUCCESS.getValue(), refundOrderService.getById(REFUND_ORDER_ID).getStatus());
    }

    @Test
    void refundFailureReconciliationAppendsFailedEventAndMarksNotified() {
        var snapshot = refundOrderService.getById(REFUND_ORDER_ID);
        when(channel.queryRefundStatus("9001", "8001")).thenReturn(RefundResponse.builder()
                .success(true)
                .status(RefundStatus.FAILED.getValue())
                .channel("ORIGINAL")
                .build());

        refundOrderService.checkRefundOrder(snapshot);

        JSONObject payload = capturePayload("payment", String.valueOf(REFUND_ORDER_ID), "pay.refund.success");
        assertEquals(RefundResultDTO.FAILED, payload.getIntValue("status"));
        assertEquals(RefundStatus.FAILED.getValue(), refundOrderService.getById(REFUND_ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject(
                "SELECT notify_status FROM refund_order WHERE id = ?", Integer.class, REFUND_ORDER_ID));
    }

    @Test
    void refundRetryNotifyAppendsEventAndMarksNotified() {
        jdbc.update("UPDATE refund_order SET status = ? WHERE id = ?",
                RefundStatus.FAILED.getValue(), REFUND_ORDER_ID);

        refundOrderService.retryNotify(refundOrderService.getById(REFUND_ORDER_ID));

        JSONObject payload = capturePayload("payment", String.valueOf(REFUND_ORDER_ID), "pay.refund.success");
        assertEquals(RefundResultDTO.FAILED, payload.getIntValue("status"));
        assertEquals(1, jdbc.queryForObject(
                "SELECT notify_status FROM refund_order WHERE id = ?", Integer.class, REFUND_ORDER_ID));
    }

    private JSONObject capturePayload(String aggregateType, String aggregateId, String eventType) {
        var payloadCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(outboxWriter).append(eq(aggregateType), eq(aggregateId), eq(eventType), payloadCaptor.capture());
        return JSON.parseObject(payloadCaptor.getValue());
    }
}
