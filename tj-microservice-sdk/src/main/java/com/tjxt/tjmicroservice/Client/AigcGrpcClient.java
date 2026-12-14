package com.tjxt.tjmicroservice.Client;

import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeItemDTO;
import com.tjxt.tjmicroservice.Model.Dto.Aigc.SubjectiveGradeSuggestionDTO;
import com.tjxt.tjmicroservice.proto.AigcServiceGrpc;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeItemRequest;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeItemResponse;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeRequest;
import com.tjxt.tjmicroservice.proto.SubjectiveGradeResponse;
import io.grpc.Status;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 学习助手（AIGC）服务 gRPC 客户端封装。
 * <p>用于考试批阅等内部场景调用大模型能力；失败时把 gRPC 错误码翻译成面向用户的明确提示，
 * 不伪造分数或评语，调用方（前端）可降级为纯手动打分。</p>
 */
@Slf4j
@RequiredArgsConstructor
public class AigcGrpcClient {

    /**
     * 自动注入 Stub（对应 {@code spring.grpc.client.channel.aigc-service}）。
     */
    private final AigcServiceGrpc.AigcServiceBlockingV2Stub stub;

    /**
     * 请求 AIGC 为一批主观题生成建议分与参考评语。
     *
     * @param reviewerId 发起请求的批阅人id（用于在 AIGC 侧记录每日调用额度与用量统计）
     * @param items      待评估的主观题列表
     * @return 每道主观题对应的建议分与评语
     * @throws BadRequestException AI 未启用、额度耗尽或调用暂不可用时抛出明确提示
     */
    public List<SubjectiveGradeSuggestionDTO> gradeSubjectiveQuestions(
            Long reviewerId, List<SubjectiveGradeItemDTO> items) {
        if (CollUtils.isEmpty(items)) {
            return Collections.emptyList();
        }
        SubjectiveGradeRequest.Builder builder = SubjectiveGradeRequest.newBuilder()
                .setReviewerId(reviewerId == null ? 0L : reviewerId);
        for (SubjectiveGradeItemDTO item : items) {
            if (item == null || item.getDetailId() == null) {
                continue;
            }
            builder.addItems(SubjectiveGradeItemRequest.newBuilder()
                    .setDetailId(item.getDetailId())
                    .setQuestionName(nullToEmpty(item.getQuestionName()))
                    .setReferenceAnswer(nullToEmpty(item.getReferenceAnswer()))
                    .setAnalysis(nullToEmpty(item.getAnalysis()))
                    .setStudentAnswer(nullToEmpty(item.getStudentAnswer()))
                    .setMaxScore(item.getMaxScore() == null ? 0 : Math.max(0, item.getMaxScore()))
                    .build());
        }
        try {
            // 大模型生成耗时显著高于普通 RPC，单独放宽截止时间到 65 秒（略大于 AIGC 默认 60s 请求超时）
            SubjectiveGradeResponse response = stub
                    .withDeadlineAfter(65, TimeUnit.SECONDS)
                    .gradeSubjectiveQuestions(builder.build());
            return response.getSuggestionsList().stream()
                    .map(AigcGrpcClient::toDto)
                    .toList();
        } catch (StatusException e) {
            throw translateError(e.getStatus(), reviewerId, items.size(), e);
        } catch (StatusRuntimeException e) {
            throw translateError(e.getStatus(), reviewerId, items.size(), e);
        }
    }

    private static SubjectiveGradeSuggestionDTO toDto(SubjectiveGradeItemResponse proto) {
        return new SubjectiveGradeSuggestionDTO()
                .setDetailId(proto.getDetailId())
                .setSuggestedScore(proto.getSuggestedScore())
                .setSuggestedComment(proto.getSuggestedComment());
    }

    private static BadRequestException translateError(Status status, Long reviewerId, int count, Exception e) {
        Status.Code code = status == null ? Status.Code.UNKNOWN : status.getCode();
        String desc = status == null ? null : status.getDescription();
        log.warn("调用 AIGC 生成主观题建议分失败：reviewerId={}, count={}, code={}, desc={}",
                reviewerId, count, code, desc, e);
        return switch (code) {
            case FAILED_PRECONDITION -> new BadRequestException(
                    desc != null && !desc.isBlank() ? desc : "AI 批阅助手暂未启用，请手动打分");
            case RESOURCE_EXHAUSTED -> new BadRequestException(
                    429, desc != null && !desc.isBlank() ? desc : "今日 AI 调用额度已用完，请手动打分");
            case INVALID_ARGUMENT -> new BadRequestException(
                    desc != null && !desc.isBlank() ? desc : "主观题批阅参数不合法");
            default -> new BadRequestException(503, "AI 建议分生成暂不可用，请手动打分");
        };
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
