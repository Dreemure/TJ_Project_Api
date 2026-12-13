package com.tjxt.payservice.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.tjxt.paydomain.Constants.PayErrorInfo;
import com.tjxt.paydomain.Constants.PayType;
import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.payservice.Enums.NotifyStatus;
import com.tjxt.payservice.Mapper.PayOrderMapper;
import com.tjxt.payservice.Third.IPayService;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.PayStatusResponse;
import com.tjxt.payservice.Third.Model.PrepayResponse;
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

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 支付单状态机单元测试：H2 内存库承载支付单，渠道与 outbox 均为 mock。
 * <p>outbox 是唯一投递通道，本类不再有 {@code StreamMqHelper}：对账成功只追加一次支付成功事件，
 * 重复/迟到对账既不会回滚状态，也不会重复追加事件。</p>
 */
class PayOrderStateTest {
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 1, 1, 12, 0);

    private final IPayService channel = mock(IPayService.class);
    private final OutboxWriter outboxWriter = mock(OutboxWriter.class);
    private PayOrderServiceImpl service;
    private JdbcTemplate jdbc;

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
        jdbc.update("""
                INSERT INTO pay_order (id, biz_order_no, pay_order_no, pay_channel_code, amount,
                                       status, notify_status, pay_over_time)
                VALUES (1, 10, 100, 'test-channel', 500, ?, ?, DATEADD('HOUR', 1, CURRENT_TIMESTAMP))
                """, PayStatus.WAIT_BUYER_PAY.getValue(), NotifyStatus.UN_CALL.getValue());

        MybatisConfiguration config = new MybatisConfiguration(
                new Environment("test", new SpringManagedTransactionFactory(), dataSource));
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(PayOrderMapper.class);
        var factory = new MybatisSqlSessionFactoryBuilder().build(config);
        service = new PayOrderServiceImpl(outboxWriter, new DataSourceTransactionManager(dataSource));
        ReflectionTestUtils.setField(service, "baseMapper", new SqlSessionTemplate(factory).getMapper(PayOrderMapper.class));
        ReflectionTestUtils.setField(service, "payServiceChannels", Map.of("test-channel", channel));
    }

    @Test
    void expiredSnapshotCannotCloseAnOrderAlreadyPaidByCallback() {
        jdbc.update("UPDATE pay_order SET pay_over_time = DATEADD('HOUR', -1, CURRENT_TIMESTAMP) WHERE id = 1");
        var snapshot = service.getById(1L);
        assertTrue(service.markPayOrderSuccess(1L, PAID_AT));

        service.checkPayOrder(snapshot);

        assertEquals(PayStatus.TRADE_SUCCESS.getValue(), service.getById(1L).getStatus());
        assertEquals(PAID_AT, service.getById(1L).getPaySuccessTime());
        // 渠道没被查询，也没有第二条事件（只有回调路径那一 次）
        verifyNoInteractions(channel);
        verify(outboxWriter, times(1)).append(any(), any(), any(), any());
    }

    @Test
    void delayedReconciliationCannotUndoOrResendSuccessfulCallback() {
        var snapshot = service.getById(1L);
        when(channel.queryPayOrderStatus("100"))
                .thenAnswer(call -> {
                    assertTrue(service.markPayOrderSuccess(1L, PAID_AT));
                    assertTrue(service.markNotifyDelivered(1L));
                    return response(PayStatus.TRADE_CLOSED);
                })
                .thenReturn(response(PayStatus.TRADE_SUCCESS));

        service.checkPayOrder(snapshot);
        service.checkPayOrder(snapshot);

        var stored = service.getById(1L);
        assertEquals(PayStatus.TRADE_SUCCESS.getValue(), stored.getStatus());
        assertEquals(NotifyStatus.SUCCESS.getValue(), stored.getNotifyStatus());
        assertEquals(PAID_AT, stored.getPaySuccessTime());
        // 迟到对账不能再追加事件
        verify(outboxWriter, times(1)).append(any(), any(), any(), any());
    }

    @Test
    void successfulReconciliationAppendsPaySuccessEventOnceAndMarksNotified() {
        var snapshot = service.getById(1L);
        when(channel.queryPayOrderStatus("100")).thenReturn(response(PayStatus.TRADE_SUCCESS));

        service.checkPayOrder(snapshot);
        service.checkPayOrder(snapshot);

        assertEquals(PAID_AT.plusSeconds(1), service.getById(1L).getPaySuccessTime());
        assertEquals(NotifyStatus.SUCCESS.getValue(), service.getById(1L).getNotifyStatus());
        // 对账成功只追加一次（不再走 notifyPaymentSuccess 的第二次 append）
        verify(outboxWriter, times(1)).append(any(), any(), any(), any());
    }

    @Test
    void delayedPrepayResultCannotMovePaidOrderBackToWaiting() {
        when(channel.createPrepayOrder("课程", "100", 500)).thenAnswer(call -> {
            assertTrue(service.markPayOrderSuccess(1L, PAID_AT));
            return PrepayResponse.builder().success(true).payUrl("test-qr").build();
        });
        PayApplyDTO request = PayApplyDTO.builder()
                .bizOrderNo(10L).bizUserId(9L).amount(500)
                .payChannelCode("test-channel").payType(PayType.NATIVE.getValue()).orderInfo("课程")
                .build();

        var error = assertThrows(BizIllegalException.class, () -> service.applyPayOrder(request));

        var stored = service.getById(1L);
        assertEquals(PayErrorInfo.PAY_ORDER_ALREADY_PAY_CODE, error.getCode());
        assertEquals(PayStatus.TRADE_SUCCESS.getValue(), stored.getStatus());
        assertNull(stored.getQrCodeUrl());
    }

    private static PayStatusResponse response(PayStatus status) {
        return PayStatusResponse.builder().success(true)
                .payStatus(status.getValue()).successTime(PAID_AT.plusSeconds(1)).build();
    }
}
