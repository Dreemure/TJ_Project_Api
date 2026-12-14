package com.tjxt.tjaigc.Grpc;

import com.tjxt.tjaigc.Service.ISubjectiveGradingService;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Model.Dto.LoginUserDTO;
import com.tjxt.tjmicroservice.Context.UserContext;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeItemDTO;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeSuggestionDTO;
import com.tjxt.tjmicroservice.proto.AigcServiceGrpc;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeItemRequest;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeItemResponse;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeRequest;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeResponse;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 学习助手（AIGC）服务 gRPC 服务端实现（AigcService）。
 * <p>目前提供主观题 AI 建议分能力，供 {@code exam-service} 在教师批阅页面按需调用。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AigcGrpcService extends AigcServiceGrpc.AigcServiceImplBase {

    private final ISubjectiveGradingService subjectiveGradingService;

    @Override
    public void gradeSubjectiveQuestions(
            SubjectiveGradeRequest request,
            StreamObserver<SubjectiveGradeResponse> responseObserver) {
        long reviewerId = request.getReviewerId();
        if (reviewerId <= 0) {
            responseObserver.onError(Status.INVALID_ARGUMENT
                    .withDescription("批阅人身份无效")
                    .asRuntimeException());
            return;
        }
        List<SubjectiveGradeItemDTO> items = new ArrayList<>(request.getItemsCount());
        for (SubjectiveGradeItemRequest protoItem : request.getItemsList()) {
            items.add(new SubjectiveGradeItemDTO()
                    .setDetailId(protoItem.getDetailId())
                    .setQuestionName(protoItem.getQuestionName())
                    .setReferenceAnswer(protoItem.getReferenceAnswer())
                    .setAnalysis(protoItem.getAnalysis())
                    .setStudentAnswer(protoItem.getStudentAnswer())
                    .setMaxScore(protoItem.getMaxScore()));
        }

        // gRPC 工作线程没有经过网关 HTTP Filter，按调用方透传的 reviewerId 临时绑定用户上下文，
        // 以便复用 ModelClient / AiUsage 的每日额度校验与用量统计，结束时务必清理。
        LoginUserDTO previous = UserContext.get();
        Long previousLegacy = com.tjxt.tjcommon.Utils.UserContext.getUser();
        LoginUserDTO reviewer = new LoginUserDTO();
        reviewer.setUserId(reviewerId);
        UserContext.set(reviewer);
        com.tjxt.tjcommon.Utils.UserContext.setUser(reviewerId);
        try {
            List<SubjectiveGradeSuggestionDTO> suggestions = subjectiveGradingService.grade(items);
            SubjectiveGradeResponse.Builder builder = SubjectiveGradeResponse.newBuilder();
            for (SubjectiveGradeSuggestionDTO suggestion : suggestions) {
                builder.addSuggestions(SubjectiveGradeItemResponse.newBuilder()
                        .setDetailId(suggestion.getDetailId() == null ? 0L : suggestion.getDetailId())
                        .setSuggestedScore(suggestion.getSuggestedScore() == null ? 0 : suggestion.getSuggestedScore())
                        .setSuggestedComment(suggestion.getSuggestedComment() == null ? "" : suggestion.getSuggestedComment())
                        .build());
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (BadRequestException e) {
            Status status = mapBadRequest(e);
            log.warn("主观题 AI 建议分请求受限：reviewerId={}, code={}, msg={}", reviewerId, e.getCode(), e.getMessage());
            responseObserver.onError(status.withDescription(e.getMessage()).asRuntimeException());
        } catch (Exception e) {
            log.error("主观题 AI 建议分处理失败：reviewerId={}, itemCount={}", reviewerId, items.size(), e);
            responseObserver.onError(Status.INTERNAL
                    .withDescription("AI 建议分生成失败：" + e.getMessage())
                    .withCause(e)
                    .asRuntimeException());
        } finally {
            if (previous != null) {
                UserContext.set(previous);
            } else {
                UserContext.clear();
            }
            if (previousLegacy != null) {
                com.tjxt.tjcommon.Utils.UserContext.setUser(previousLegacy);
            } else {
                com.tjxt.tjcommon.Utils.UserContext.removeUser();
            }
        }
    }

    private static Status mapBadRequest(BadRequestException e) {
        if (e.getCode() == 429) {
            return Status.RESOURCE_EXHAUSTED;
        }
        if (e.getCode() == 503) {
            return Status.UNAVAILABLE;
        }
        String msg = e.getMessage();
        if (msg != null && msg.contains("暂未启用")) {
            return Status.FAILED_PRECONDITION;
        }
        return Status.INVALID_ARGUMENT;
    }
}
