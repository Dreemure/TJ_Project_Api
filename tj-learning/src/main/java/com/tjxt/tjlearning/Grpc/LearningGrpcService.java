package com.tjxt.tjlearning.Grpc;

import com.tjxt.tjlearning.Service.ILearningLessonService;
import com.tjxt.tjlearning.Service.ILearningRecordService;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningLessonDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningRecordDTO;
import com.tjxt.tjmicroservice.proto.CountLearningLessonByCourseRequest;
import com.tjxt.tjmicroservice.proto.CountLearningLessonByCourseResponse;
import com.tjxt.tjmicroservice.proto.IsLessonValidRequest;
import com.tjxt.tjmicroservice.proto.IsLessonValidResponse;
import com.tjxt.tjmicroservice.proto.LearningServiceGrpc;
import com.tjxt.tjmicroservice.proto.QueryLearningRecordByCourseRequest;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 学习服务 gRPC 服务端实现（LearningService）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code LearningServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口在 {@code learning-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code LearningGrpcClient} 负责 proto → 业务 DTO 的转换与降级，
 * 本类负责业务 DTO → proto，**不做降级**（失败就返回 gRPC 错误码，由调用方决定怎么兜底）。</p>
 *
 * <p><b>用户上下文</b>：{@code isLessonValid} 依赖 {@code UserContext}，它由 SDK 的
 * {@code UserRelayServerInterceptor} 从 gRPC Metadata 的 {@code user-info} 还原，本类无需自行解析。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LearningGrpcService extends LearningServiceGrpc.LearningServiceImplBase {

    private final ILearningLessonService lessonService;

    private final ILearningRecordService recordService;

    /** 统计课程的学习课表数量 */
    @Override
    public void countLearningLessonByCourse(CountLearningLessonByCourseRequest request,
                                            StreamObserver<CountLearningLessonByCourseResponse> responseObserver) {
        Long courseId = request.getCourseId();
        try {
            Integer count = lessonService.countLearningLessonByCourse(courseId);
            responseObserver.onNext(CountLearningLessonByCourseResponse.newBuilder()
                    .setCount(count == null ? 0 : count)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "countLearningLessonByCourse", courseId, e);
        }
    }

    /** 判断课程学习是否有效（无权限时返回 lessonId = 0） */
    @Override
    public void isLessonValid(IsLessonValidRequest request,
                              StreamObserver<IsLessonValidResponse> responseObserver) {
        Long courseId = request.getCourseId();
        try {
            Long lessonId = lessonService.isLessonValid(courseId);
            responseObserver.onNext(IsLessonValidResponse.newBuilder()
                    .setLessonId(lessonId == null ? 0L : lessonId)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "isLessonValid", courseId, e);
        }
    }

    /** 根据课程id查询学习记录 */
    @Override
    public void queryLearningRecordByCourse(QueryLearningRecordByCourseRequest request,
                                            StreamObserver<com.tjxt.tjmicroservice.proto.LearningLessonDTO> responseObserver) {
        Long courseId = request.getCourseId();
        try {
            LearningLessonDTO dto = recordService.queryLearningRecordByCourse(courseId);
            responseObserver.onNext(toProto(dto));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryLearningRecordByCourse", courseId, e);
        }
    }

    /**
     * 业务 DTO → proto。proto 的标量字段不接受 null，这里逐个兜底，避免拆箱 NPE。
     */
    private com.tjxt.tjmicroservice.proto.LearningLessonDTO toProto(LearningLessonDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.LearningLessonDTO.getDefaultInstance();
        }
        var builder = com.tjxt.tjmicroservice.proto.LearningLessonDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setLatestSectionId(dto.getLatestSectionId() == null ? 0L : dto.getLatestSectionId());
        if (dto.getRecords() != null) {
            for (LearningRecordDTO r : dto.getRecords()) {
                builder.addRecords(com.tjxt.tjmicroservice.proto.LearningRecordDTO.newBuilder()
                        .setSectionId(r.getSectionId() == null ? 0L : r.getSectionId())
                        .setMoment(r.getMoment() == null ? 0 : r.getMoment())
                        .setFinished(Boolean.TRUE.equals(r.getFinished()))
                        .build());
            }
        }
        return builder.build();
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     */
    private void onError(StreamObserver<?> responseObserver, String method, Long courseId, Exception e) {
        log.error("gRPC 服务端处理失败：{}, courseId={}", method, courseId, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
