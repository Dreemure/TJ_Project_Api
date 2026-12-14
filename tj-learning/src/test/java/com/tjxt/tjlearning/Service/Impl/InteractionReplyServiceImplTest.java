package com.tjxt.tjlearning.Service.Impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjlearning.Entity.InteractionQuestion;
import com.tjxt.tjlearning.Entity.InteractionReply;
import com.tjxt.tjlearning.Mapper.InteractionQuestionMapper;
import com.tjxt.tjlearning.Mapper.InteractionReplyMapper;
import com.tjxt.tjlearning.Model.Dto.ReplyDTO;
import com.tjxt.tjlearning.Service.IInteractionQuestionService;
import com.tjxt.tjmicroservice.Client.RemarkGrpcClient;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@link InteractionReplyServiceImpl#saveReply(ReplyDTO)} 的站内通知单元测试：
 * <ul>
 *     <li>评论/回复（{@code answerId != null}）通知被回复人（{@code targetUserId}），并遵循 afterCommit 守卫；</li>
 *     <li>自己回复自己、{@code targetUserId} 为空或 &le; 0 时跳过通知；</li>
 *     <li>回答问题（{@code answerId == null}）仍通知提问者，且自己回答自己跳过。</li>
 * </ul>
 */
class InteractionReplyServiceImplTest {

    private static final long QUESTION_ID = 5001L;
    private static final long ANSWER_ID = 6001L;
    private static final long QUESTION_OWNER_ID = 1001L;
    private static final long TARGET_USER_ID = 1002L;
    private static final long REPLIER_ID = 1003L;

    private static final MapperBuilderAssistant ASSISTANT =
            new MapperBuilderAssistant(new MybatisConfiguration(), "");

    @BeforeAll
    static void initTableInfo() {
        TableInfoHelper.initTableInfo(ASSISTANT, InteractionReply.class);
        TableInfoHelper.initTableInfo(ASSISTANT, InteractionQuestion.class);
    }

    private InteractionReplyMapper replyMapper;
    private InteractionQuestionMapper questionMapper;
    private IInteractionQuestionService questionService;
    private StreamMqHelper mqHelper;
    private MessageGrpcClient messageClient;
    private InteractionReplyServiceImpl replyService;

    @BeforeEach
    void setUp() {
        replyMapper = mock(InteractionReplyMapper.class);
        questionMapper = mock(InteractionQuestionMapper.class);
        questionService = mock(IInteractionQuestionService.class);
        mqHelper = mock(StreamMqHelper.class);
        messageClient = mock(MessageGrpcClient.class);

        when(replyMapper.insert(any(InteractionReply.class))).thenReturn(1);
        when(replyMapper.update(any(), any())).thenReturn(1);
        when(questionMapper.update(any(), any())).thenReturn(1);
        when(questionService.lambdaUpdate()).thenAnswer(inv -> new LambdaUpdateChainWrapper<>(questionMapper));

        replyService = new InteractionReplyServiceImpl(
                questionService,
                mock(UserGrpcClient.class),
                mock(RemarkGrpcClient.class),
                mqHelper,
                messageClient,
                Runnable::run);
        ReflectionTestUtils.setField(replyService, "baseMapper", replyMapper);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
        UserContext.removeUser();
    }

    @Test
    void commentReplyNotifiesTargetUserAfterCommit() {
        UserContext.setUser(REPLIER_ID);
        ReplyDTO dto = commentReplyDto(TARGET_USER_ID);

        TransactionSynchronizationManager.initSynchronization();
        replyService.saveReply(dto);

        // 事务未提交前不得提前发通知
        verifyNoInteractions(messageClient);

        List<TransactionSynchronization> synchronizations =
                TransactionSynchronizationManager.getSynchronizations();
        assertThat(synchronizations).hasSize(1);
        synchronizations.forEach(TransactionSynchronization::afterCommit);

        verify(messageClient).createInboxNoticeAsync(
                eq(TARGET_USER_ID),
                eq(InboxNoticeType.QA),
                eq("收到新的评论回复"),
                eq("有人回复了你的内容，点击查看"),
                eq(QUESTION_ID),
                eq(InboxJumpType.QA),
                eq(null));
    }

    @Test
    void commentReplyToSelfSkipsNotification() {
        UserContext.setUser(TARGET_USER_ID);
        ReplyDTO dto = commentReplyDto(TARGET_USER_ID);

        replyService.saveReply(dto);

        verifyNoInteractions(messageClient);
    }

    @Test
    void commentReplyWithoutValidTargetUserSkipsNotification() {
        UserContext.setUser(REPLIER_ID);

        replyService.saveReply(commentReplyDto(null));
        replyService.saveReply(commentReplyDto(0L));

        verifyNoInteractions(messageClient);
    }

    @Test
    void answerNotifiesQuestionOwner() {
        UserContext.setUser(REPLIER_ID);
        InteractionQuestion question = new InteractionQuestion();
        question.setId(QUESTION_ID);
        question.setUserId(QUESTION_OWNER_ID);
        when(questionService.getById(QUESTION_ID)).thenReturn(question);

        ReplyDTO dto = new ReplyDTO();
        dto.setQuestionId(QUESTION_ID);
        dto.setAnswerId(null);
        dto.setContent("这是回答内容");
        dto.setIsStudent(true);

        replyService.saveReply(dto);

        verify(messageClient).createInboxNoticeAsync(
                eq(QUESTION_OWNER_ID),
                eq(InboxNoticeType.QA),
                eq("收到新的回答"),
                eq("有人回答了你的问题，点击查看"),
                eq(QUESTION_ID),
                eq(InboxJumpType.QA),
                eq(null));
    }

    private ReplyDTO commentReplyDto(Long targetUserId) {
        ReplyDTO dto = new ReplyDTO();
        dto.setQuestionId(QUESTION_ID);
        dto.setAnswerId(ANSWER_ID);
        dto.setTargetReplyId(ANSWER_ID);
        dto.setTargetUserId(targetUserId);
        dto.setContent("赞同这个观点");
        dto.setIsStudent(true);
        return dto;
    }
}
