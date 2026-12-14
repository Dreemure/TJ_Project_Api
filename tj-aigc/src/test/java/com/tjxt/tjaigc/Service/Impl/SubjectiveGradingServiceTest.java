package com.tjxt.tjaigc.Service.Impl;

import com.alibaba.fastjson2.JSONObject;
import com.tjxt.tjaigc.Client.ModelClient;
import com.tjxt.tjaigc.Config.AiProperties;
import com.tjxt.tjaigc.Grpc.AigcGrpcService;
import com.tjxt.tjaigc.Support.AiContentGuard;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeItemDTO;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeSuggestionDTO;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeItemRequest;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeRequest;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeResponse;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import io.grpc.stub.StreamObserver;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 主观题 AI 辅助批阅服务与 gRPC 端点测试。
 */
class SubjectiveGradingServiceTest {

    private final ModelClient modelClient = mock(ModelClient.class);
    private final AiContentGuard guard = new AiContentGuard(new AiProperties());
    private final SubjectiveGradingServiceImpl service = new SubjectiveGradingServiceImpl(modelClient, guard);

    @Test
    @DisplayName("空白作答直接建议 0 分，不调用大模型")
    void blankAnswersReturnZeroWithoutModelCall() throws Exception {
        List<SubjectiveGradeSuggestionDTO> result = service.grade(List.of(
                new SubjectiveGradeItemDTO().setDetailId(1L).setMaxScore(10).setStudentAnswer("   ")));

        assertEquals(1, result.size());
        assertEquals(1L, result.getFirst().getDetailId());
        assertEquals(0, result.getFirst().getSuggestedScore());
        assertEquals("未作答", result.getFirst().getSuggestedComment());
        verify(modelClient, never()).json(any(), any());
    }

    @Test
    @DisplayName("解析 Markdown 代码块中的 JSON，夹紧越界分数，并对输入敏感信息脱敏")
    void parsesFencedJsonClampsScoresAndMasksStudentPii() throws Exception {
        JSONObject modelResponse = JSONObject.parseObject("""
                {
                  "choices": [
                    {
                      "message": {
                        "content": "```json\\n{\\"suggestions\\":[{\\"detailId\\":10,\\"suggestedScore\\":99,\\"suggestedComment\\":\\"要点完整\\"},{\\"detailId\\":11,\\"suggestedScore\\":-3,\\"suggestedComment\\":\\"答非所问\\"}]}\\n```"
                      }
                    }
                  ]
                }
                """);
        when(modelClient.json(eq("/chat/completions"), any())).thenReturn(modelResponse);

        List<SubjectiveGradeItemDTO> items = List.of(
                new SubjectiveGradeItemDTO().setDetailId(10L).setMaxScore(15)
                        .setQuestionName("解释事务隔离级别")
                        .setStudentAnswer("联系我 13800138000，RC/RR 可避免脏读"),
                new SubjectiveGradeItemDTO().setDetailId(11L).setMaxScore(10)
                        .setQuestionName("解释 B+ 树")
                        .setStudentAnswer("随便写点"),
                new SubjectiveGradeItemDTO().setDetailId(12L).setMaxScore(5)
                        .setQuestionName("空白题")
                        .setStudentAnswer(""));

        LoginUserDTO reviewer = new LoginUserDTO();
        reviewer.setUserId(88L);
        UserContext.set(reviewer);
        List<SubjectiveGradeSuggestionDTO> result;
        try {
            result = service.grade(items);
        } finally {
            UserContext.clear();
        }

        ArgumentCaptor<Object> bodyCaptor = ArgumentCaptor.forClass(Object.class);
        verify(modelClient).json(eq("/chat/completions"), bodyCaptor.capture());
        String sentJson = bodyCaptor.getValue().toString();
        assertFalse(sentJson.contains("13800138000"), "学员作答中的手机号发给模型前应被脱敏");

        assertEquals(3, result.size());
        assertEquals(15, result.get(0).getSuggestedScore(), "99 应夹紧到满分 15");
        assertEquals("要点完整", result.get(0).getSuggestedComment());
        assertEquals(0, result.get(1).getSuggestedScore(), "-3 应夹紧到 0");
        assertEquals("答非所问", result.get(1).getSuggestedComment());
        assertEquals(0, result.get(2).getSuggestedScore());
        assertEquals("未作答", result.get(2).getSuggestedComment());
    }

    @Test
    @DisplayName("gRPC 入口：正确传递与清理 UserContext，并把额度不足翻译成 RESOURCE_EXHAUSTED")
    void grpcServicePropagatesContextAndMapsErrors() throws Exception {
        AigcGrpcService grpcService = new AigcGrpcService(service);
        when(modelClient.json(eq("/chat/completions"), any()))
                .thenThrow(new BadRequestException(429, "今天的学习助手调用额度已用完"));

        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        grpcService.gradeSubjectiveQuestions(
                SubjectiveGradeRequest.newBuilder()
                        .setReviewerId(88L)
                        .addItems(SubjectiveGradeItemRequest.newBuilder()
                                .setDetailId(10L)
                                .setQuestionName("题干")
                                .setStudentAnswer("有内容")
                                .setMaxScore(10)
                                .build())
                        .build(),
                new StreamObserver<>() {
                    @Override
                    public void onNext(SubjectiveGradeResponse value) {}

                    @Override
                    public void onError(Throwable t) {
                        errorRef.set(t);
                    }

                    @Override
                    public void onCompleted() {}
                });

        assertNotNull(errorRef.get());
        assertTrue(errorRef.get() instanceof StatusRuntimeException);
        assertEquals(Status.Code.RESOURCE_EXHAUSTED, ((StatusRuntimeException) errorRef.get()).getStatus().getCode());
        assertNull(UserContext.get(), "gRPC 结束后必须清理 UserContext");
        assertNull(com.tjxt.tjcommon.Utils.UserContext.getUser(), "gRPC 结束后必须清理旧版 UserContext");
    }
}
