package com.tjxt.tjlearning.Mq;

import com.tjxt.tjlearning.Enums.PointsRecordType;
import com.tjxt.tjlearning.Mq.Message.SignInMessage;
import com.tjxt.tjlearning.Service.IPointsRecordService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.function.Consumer;

/**
 * 接收并处理学习积分消费者相关的业务事件。
 */
@Configuration
@RequiredArgsConstructor
public class LearningPointsConsumer {

    private final IPointsRecordService recordService;

    /**
     * QA 问答回答
     *
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenWriteReplyMessage() {
        return userId -> recordService.addPointsRecord(userId, 5, PointsRecordType.QA);
    }

    /**
     * 签到
     *
     * @return 消费者
     */
    @Bean
    public Consumer<SignInMessage> listenSignInMessage() {
        return message -> recordService.addPointsRecord(
                message.getUserId(), message.getPoints(), PointsRecordType.SIGN);
    }

    /**
     * 学习小节
     *
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenLearnSectionMessage() {
        return userId -> recordService.addPointsRecord(userId, 10, PointsRecordType.LEARNING);
    }

    /**
     * 写笔记
     *
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenWriteNodeMessage() {
        return userId -> recordService.addPointsRecord(userId, 3, PointsRecordType.NOTE);
    }

    /**
     * 笔记被采集
     *
     * @return 消费者
     */
    @Bean
    public Consumer<Long> listenNodeGatheredMessage() {
        return userId -> recordService.addPointsRecord(userId, 2, PointsRecordType.NOTE);
    }
}
