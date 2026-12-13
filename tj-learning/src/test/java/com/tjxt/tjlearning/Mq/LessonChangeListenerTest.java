package com.tjxt.tjlearning.Mq;

import com.tjxt.tjcommon.Autoconfigure.Outbox.IdempotentConsumer;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxStreamPublisher;
import com.tjxt.tjlearning.Service.ILearningLessonService;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 学习服务 order.pay 消费者的 outboxEventId 去重测试。
 */
class LessonChangeListenerTest {

    private ILearningLessonService lessonService;
    private IdempotentConsumer idempotentConsumer;
    private LessonChangeListener listener;

    private static PlatformTransactionManager transactionManager() {
        PlatformTransactionManager manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(org.mockito.ArgumentMatchers.any())).thenReturn(new SimpleTransactionStatus());
        return manager;
    }

    @BeforeEach
    void setUp() {
        lessonService = mock(ILearningLessonService.class);
        idempotentConsumer = mock(IdempotentConsumer.class);
        listener = new LessonChangeListener(lessonService, idempotentConsumer, transactionManager());
    }

    @Test
    void duplicateOrderPayIsAckedWithoutBusinessCall() {
        OrderBasicDTO order = order();
        when(idempotentConsumer.tryConsume("learning", "order.pay", "55")).thenReturn(false);

        listener.listenLessonPay().accept(message(order, 55L));

        verify(idempotentConsumer).tryConsume("learning", "order.pay", "55");
        verify(lessonService, never()).addUserLessons(anyLong(), anyList(), anyString());
    }

    @Test
    void firstOrderPayAddsLessons() {
        OrderBasicDTO order = order();
        when(idempotentConsumer.tryConsume("learning", "order.pay", "55")).thenReturn(true);

        listener.listenLessonPay().accept(message(order, 55L));

        verify(lessonService).addUserLessons(1L, List.of(101L, 102L), "order.pay:7");
    }

    @Test
    void orderPayWithoutOutboxHeaderStillCallsBusiness() {
        OrderBasicDTO order = order();

        listener.listenLessonPay().accept(MessageBuilder.withPayload(order).build());

        verify(lessonService).addUserLessons(1L, List.of(101L, 102L), "order.pay:7");
        verifyNoInteractions(idempotentConsumer);
    }

    @Test
    void duplicateOrderRefundIsAckedWithoutBusinessCall() {
        OrderBasicDTO order = order();
        when(idempotentConsumer.tryConsume("learning", "order.refund", "56")).thenReturn(false);

        listener.listenLessonRefund().accept(message(order, 56L));

        verify(idempotentConsumer).tryConsume("learning", "order.refund", "56");
        verify(lessonService, never()).deleteCourseFromLesson(anyLong(), anyLong(), anyString());
    }

    @Test
    void firstOrderRefundDeletesCourse() {
        OrderBasicDTO order = order();
        when(idempotentConsumer.tryConsume("learning", "order.refund", "56")).thenReturn(true);

        listener.listenLessonRefund().accept(message(order, 56L));

        verify(lessonService).deleteCourseFromLesson(1L, 101L, "order.refund:7");
    }

    @Test
    void orderRefundWithoutOutboxHeaderStillCallsBusiness() {
        OrderBasicDTO order = order();

        listener.listenLessonRefund().accept(MessageBuilder.withPayload(order).build());

        verify(lessonService).deleteCourseFromLesson(1L, 101L, "order.refund:7");
        verifyNoInteractions(idempotentConsumer);
    }

    private static OrderBasicDTO order() {
        return OrderBasicDTO.builder()
                .orderId(7L)
                .userId(1L)
                .courseIds(List.of(101L, 102L))
                .build();
    }

    private static <T> Message<T> message(T payload, long outboxEventId) {
        return MessageBuilder.withPayload(payload)
                .setHeader(OutboxStreamPublisher.EVENT_ID_HEADER, outboxEventId)
                .build();
    }
}
