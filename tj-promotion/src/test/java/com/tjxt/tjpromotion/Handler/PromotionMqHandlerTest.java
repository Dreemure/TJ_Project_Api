package com.tjxt.tjpromotion.Handler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.tjxt.tjcommon.Autoconfigure.Outbox.IdempotentConsumer;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxStreamPublisher;
import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 领券消息消费端幂等的单测。
 *
 * <p>不连 MQ、不连库：{@link IdempotentConsumer} 和业务 service 都是 mock，
 * {@link TransactionTemplate} 用一个只记录 commit/rollback 的 mock 事务管理器构造。</p>
 */
@ExtendWith(MockitoExtension.class)
class PromotionMqHandlerTest {

    private static final Long USER_ID = 1001L;
    private static final Long COUPON_ID = 2002L;
    private static final long OUTBOX_EVENT_ID = 42L;

    @Mock
    private IUserCouponService userCouponService;

    @Mock
    private IdempotentConsumer idempotentConsumer;

    @Mock
    private PlatformTransactionManager transactionManager;

    private Consumer<Message<UserCouponDTO>> consumer;

    @BeforeEach
    void setUp() {
        PromotionMqHandler handler = new PromotionMqHandler(
                userCouponService, idempotentConsumer, new TransactionTemplate(transactionManager));
        consumer = handler.listenCouponReceive();
    }

    @Test
    @DisplayName("重复投递：tryConsume 返回 false 时直接 ACK，业务落库一次都不调用")
    void duplicateDelivery_shouldAckWithoutCallingService() {
        when(idempotentConsumer.tryConsume("promotion", "coupon.receive", String.valueOf(OUTBOX_EVENT_ID)))
                .thenReturn(false);

        consumer.accept(messageWithEventId(OUTBOX_EVENT_ID));

        verifyNoInteractions(userCouponService);
        // 正常返回 = ACK（抛异常才会触发重投/死信）
    }

    @Test
    @DisplayName("首次投递：带 outboxEventId 时先按 promotion/coupon.receive/<id> 登记，再落库")
    void firstDelivery_withEventId_shouldConsumeThenProcess() {
        when(idempotentConsumer.tryConsume("promotion", "coupon.receive", String.valueOf(OUTBOX_EVENT_ID)))
                .thenReturn(true);

        consumer.accept(messageWithEventId(OUTBOX_EVENT_ID));

        InOrder order = inOrder(idempotentConsumer, userCouponService);
        order.verify(idempotentConsumer).tryConsume("promotion", "coupon.receive", String.valueOf(OUTBOX_EVENT_ID));
        order.verify(userCouponService).checkAndCreateUserCoupon(any(UserCouponDTO.class));
    }

    @Test
    @DisplayName("缺少 outboxEventId 头（手动回放）：跳过 processed_event，照常落库且只告警一次")
    void headerAbsent_shouldProcessAnywayAndWarnOnce() {
        Logger logger = (Logger) LoggerFactory.getLogger(PromotionMqHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            // 连投两次：第二次也应处理（没有事件 id 可去重），但 WARN 只打一次
            consumer.accept(messageWithoutEventId());
            consumer.accept(messageWithoutEventId());
        } finally {
            logger.detachAppender(appender);
        }

        verify(userCouponService, times(2)).checkAndCreateUserCoupon(any(UserCouponDTO.class));
        verifyNoInteractions(idempotentConsumer);
        long warns = appender.list.stream().filter(e -> e.getLevel() == Level.WARN).count();
        assertEquals(1, warns, "缺少 outboxEventId 的 WARN 只应打印一次");
    }

    @Test
    @DisplayName("落库抛异常时回滚事务：processed_event 与业务写入同生共死，重投还能再处理")
    void processingFailure_shouldRollbackSoRetryCanReprocess() {
        when(idempotentConsumer.tryConsume("promotion", "coupon.receive", String.valueOf(OUTBOX_EVENT_ID)))
                .thenReturn(true);
        doThrow(new IllegalStateException("db down"))
                .when(userCouponService).checkAndCreateUserCoupon(any(UserCouponDTO.class));

        assertThrows(IllegalStateException.class,
                () -> consumer.accept(messageWithEventId(OUTBOX_EVENT_ID)));

        verify(transactionManager).rollback(isNull());
        verify(transactionManager, never()).commit(isNull());
    }

    private static Message<UserCouponDTO> messageWithEventId(long eventId) {
        return MessageBuilder.withPayload(userCoupon())
                .setHeader(OutboxStreamPublisher.EVENT_ID_HEADER, eventId)
                .build();
    }

    private static Message<UserCouponDTO> messageWithoutEventId() {
        return MessageBuilder.withPayload(userCoupon()).build();
    }

    private static UserCouponDTO userCoupon() {
        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(USER_ID);
        uc.setCouponId(COUPON_ID);
        return uc;
    }
}
