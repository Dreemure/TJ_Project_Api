package com.tjxt.tjxeam.Grpc;

import com.google.protobuf.Empty;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionBizDTO;
import com.tjxt.tjmicroservice.Model.Dto.Exam.QuestionDTO;
import com.tjxt.tjmicroservice.proto.CountSubjectNumOfTeacherRequest;
import com.tjxt.tjmicroservice.proto.CountSubjectNumOfTeacherResponse;
import com.tjxt.tjmicroservice.proto.ExamServiceGrpc;
import com.tjxt.tjmicroservice.proto.QuestionBizList;
import com.tjxt.tjmicroservice.proto.QuestionList;
import com.tjxt.tjmicroservice.proto.QueryQuestionByIdsRequest;
import com.tjxt.tjmicroservice.proto.QueryQuestionIdsByBizIdsRequest;
import com.tjxt.tjmicroservice.proto.QueryQuestionScoresByBizIdsRequest;
import com.tjxt.tjmicroservice.proto.QueryQuestionScoresByBizIdsResponse;
import com.tjxt.tjmicroservice.proto.QueryQuestionScoresRequest;
import com.tjxt.tjmicroservice.proto.QueryQuestionScoresResponse;
import com.tjxt.tjmicroservice.proto.SaveQuestionBizInfoBatchRequest;
import com.tjxt.tjxeam.Service.IQuestionBizService;
import com.tjxt.tjxeam.Service.IQuestionService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 题目服务 gRPC 服务端实现（ExamService）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code ExamServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口在 {@code exam-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code ExamGrpcClient} 负责 proto → 业务 DTO 的转换与降级，
 * 本类负责业务 DTO → proto，**不做降级**（失败就返回 gRPC 错误码，由调用方决定怎么兜底）。</p>
 *
 * <p><b>包名说明</b>：项目里 exam 模块的包名是 {@code com.tjxt.tjxeam}（历史拼写，非笔误），
 * 与 {@code XeamApplication}、Nacos 里 {@code tj.swagger.package-path} 保持一致。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExamGrpcService extends ExamServiceGrpc.ExamServiceImplBase {

    private final IQuestionService questionService;

    private final IQuestionBizService bizService;

    /**
     * 批量保存题目与业务的关联信息（业务侧为"先按业务id删旧、再批量插新"，整体在一个事务里）
     *
     * @param request save问题业务信息批量的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void saveQuestionBizInfoBatch(SaveQuestionBizInfoBatchRequest request,
                                         StreamObserver<Empty> responseObserver) {
        List<com.tjxt.tjmicroservice.proto.QuestionBizDTO> protoList = request.getQuestionBizInfosList();
        try {
            List<QuestionBizDTO> bizList = new ArrayList<>(protoList.size());
            for (com.tjxt.tjmicroservice.proto.QuestionBizDTO proto : protoList) {
                bizList.add(toBizQuestionBiz(proto));
            }
            bizService.saveQuestionBizInfoBatch(bizList);
            responseObserver.onNext(Empty.getDefaultInstance());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "saveQuestionBizInfoBatch", protoList.size(), e);
        }
    }

    /**
     * 根据业务id列表查询题目id列表（返回的是 bizId + questionId 的关联对）
     *
     * @param request 查询问题ID列表by业务ID列表的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryQuestionIdsByBizIds(QueryQuestionIdsByBizIdsRequest request,
                                         StreamObserver<QuestionBizList> responseObserver) {
        List<Long> bizIds = request.getBizIdsList();
        try {
            List<QuestionBizDTO> list = bizService.queryQuestionIdsByBizIds(bizIds);
            QuestionBizList.Builder builder = QuestionBizList.newBuilder();
            if (list != null) {
                for (QuestionBizDTO dto : list) {
                    builder.addQuestionBizInfos(toProtoQuestionBiz(dto));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryQuestionIdsByBizIds", bizIds, e);
        }
    }

    /**
     * 根据业务id列表查询题目总分（bizId → score），业务侧直接用 SQL 聚合，避免把题目全量捞回来再算
     *
     * @param request 查询问题分值by业务ID列表的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryQuestionScoresByBizIds(QueryQuestionScoresByBizIdsRequest request,
                                            StreamObserver<QueryQuestionScoresByBizIdsResponse> responseObserver) {
        List<Long> bizIds = request.getBizIdsList();
        try {
            Map<Long, Integer> scores = bizService.queryQuestionScoresByBizIds(bizIds);
            responseObserver.onNext(QueryQuestionScoresByBizIdsResponse.newBuilder()
                    .putAllScores(withoutNullValues(scores))
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryQuestionScoresByBizIds", bizIds, e);
        }
    }

    /**
     * 根据题目id列表查询题目详情（题干、选项、答案、解析等，题干与详情表在业务侧拼装）
     *
     * @param request 查询问题byID列表的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryQuestionByIds(QueryQuestionByIdsRequest request,
                                   StreamObserver<QuestionList> responseObserver) {
        List<Long> ids = request.getIdsList();
        try {
            List<QuestionDTO> list = questionService.queryQuestionByIds(ids);
            List<com.tjxt.tjmicroservice.proto.QuestionDTO> questions = new ArrayList<>();
            if (list != null) {
                for (QuestionDTO dto : list) {
                    questions.add(toProtoQuestion(dto));
                }
            }
            responseObserver.onNext(QuestionList.newBuilder()
                    .addAllQuestions(questions)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryQuestionByIds", ids, e);
        }
    }

    /**
     * 按创建人统计题目数量（createrId → 题目数量）。
     *
     * <p><b>关于方法名里的 "Subject"</b>：本项目里 Subject 就是"题目" —— 见 {@code SubNumAndCourseNumDTO.subjectNum}
     * 的注释"老师出题数"，以及 tj-course 侧 {@code countSubjectNumAndCourseNumOfTeacher} 的用法。
     * 所以这个名字语义是"统计教师的题目数"，不是"学科数"。</p>
     *
     * <p>实现与 REST 孪生接口口径一致：{@code QuestionController#countSubjectNumOfTeacher}（GET /numOfTeacher）
     * 同样调 {@code IQuestionService#countQuestionNumOfCreater}，不会出现两套统计。</p>
     * @param request 数量题目numof教师的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void countSubjectNumOfTeacher(CountSubjectNumOfTeacherRequest request,
                                         StreamObserver<CountSubjectNumOfTeacherResponse> responseObserver) {
        List<Long> createrIds = request.getCreaterIdsList();
        try {
            Map<Long, Integer> numOfTeacher = questionService.countQuestionNumOfCreater(createrIds);
            responseObserver.onNext(CountSubjectNumOfTeacherResponse.newBuilder()
                    .putAllNumOfTeacher(withoutNullValues(numOfTeacher))
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "countSubjectNumOfTeacher", createrIds, e);
        }
    }

    /**
     * 查询题目分数（id → 分数），供学习/考试等场景核算总分，一次可传多个题目id
     *
     * @param request 查询问题分值的请求参数
     * @param responseObserver 用于发送结果或错误并结束RPC的观察者
     */
    @Override
    public void queryQuestionScores(QueryQuestionScoresRequest request,
                                    StreamObserver<QueryQuestionScoresResponse> responseObserver) {
        List<Long> ids = request.getIdList();
        try {
            Map<Long, Integer> scores = questionService.queryQuestionScores(ids);
            responseObserver.onNext(QueryQuestionScoresResponse.newBuilder()
                    .putAllScores(withoutNullValues(scores))
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryQuestionScores", ids, e);
        }
    }

    // ==================== 转换与工具方法 ====================

    /**
     * proto 版 QuestionBizDTO → 业务版 QuestionBizDTO。
     * <p>两个类同名不同包，业务版在 import 里，proto 版用全限定名引用。</p>
     */
    private QuestionBizDTO toBizQuestionBiz(com.tjxt.tjmicroservice.proto.QuestionBizDTO proto) {
        if (proto == null) {
            return new QuestionBizDTO();
        }
        return new QuestionBizDTO()
                .setBizId(proto.getBizId())
                .setQuestionId(proto.getQuestionId());
    }

    /**
     * 业务版 QuestionBizDTO → proto 版 QuestionBizDTO。
     * <p>proto 的标量字段不接受 null，这里逐个兜底，避免拆箱 NPE。</p>
     */
    private com.tjxt.tjmicroservice.proto.QuestionBizDTO toProtoQuestionBiz(QuestionBizDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.QuestionBizDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.QuestionBizDTO.newBuilder()
                .setBizId(dto.getBizId() == null ? 0L : dto.getBizId())
                .setQuestionId(dto.getQuestionId() == null ? 0L : dto.getQuestionId())
                .build();
    }

    /**
     * 业务版 QuestionDTO → proto 版 QuestionDTO。
     * <p>proto3 没有 null 语义，String 兜底空串、int 兜底 0；
     * {@code options} 是 repeated，业务侧为 null 时保持默认空列表。</p>
     */
    private com.tjxt.tjmicroservice.proto.QuestionDTO toProtoQuestion(QuestionDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.QuestionDTO.getDefaultInstance();
        }
        var builder = com.tjxt.tjmicroservice.proto.QuestionDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setName(dto.getName() == null ? "" : dto.getName())
                .setType(dto.getType() == null ? "" : dto.getType())
                .setDifficulty(dto.getDifficulty() == null ? 0 : dto.getDifficulty())
                .setScore(dto.getScore() == null ? 0 : dto.getScore())
                .setAnswer(dto.getAnswer() == null ? "" : dto.getAnswer())
                .setAnalysis(dto.getAnalysis() == null ? "" : dto.getAnalysis());
        if (dto.getOptions() != null) {
            builder.addAllOptions(dto.getOptions());
        }
        return builder.build();
    }

    /**
     * 清洗统计结果，供 proto 的 {@code map<int64,int32>} 使用。
     *
     * <p>为什么需要：proto 的 map 在 Java 侧是 {@code Map<Long, Integer>}，但 putAll 时会拆箱成 int，
     * 一旦业务侧给出 null 值（例如题目没填分值）就会抛 NPE，让整次统计调用失败；
     * key 为 null 则无法映射成 int64，直接丢弃。</p>
     */
    private Map<Long, Integer> withoutNullValues(Map<Long, Integer> scores) {
        if (scores == null || scores.isEmpty()) {
            return Map.of();
        }
        Map<Long, Integer> result = new HashMap<>(scores.size());
        for (Map.Entry<Long, Integer> entry : scores.entrySet()) {
            if (entry.getKey() != null) {
                result.put(entry.getKey(), entry.getValue() == null ? 0 : entry.getValue());
            }
        }
        return result;
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     */
    private void onError(StreamObserver<?> responseObserver, String method, Object param, Exception e) {
        log.error("gRPC 服务端处理失败：{}, param={}", method, param, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
