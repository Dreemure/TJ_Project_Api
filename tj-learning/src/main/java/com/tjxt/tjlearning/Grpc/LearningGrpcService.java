package com.tjxt.tjlearning.Grpc;

import com.tjxt.tjlearning.Service.IBizOwnerService;
import com.tjxt.tjlearning.Service.ILearningLessonService;
import com.tjxt.tjlearning.Service.ILearningRecordService;
import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningLessonDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningRecordDTO;
import com.tjxt.tjmicroservice.proto.CountLearningLessonByCourseRequest;
import com.tjxt.tjmicroservice.proto.CountLearningLessonByCourseResponse;
import com.tjxt.tjmicroservice.proto.GetBizOwnerRequest;
import com.tjxt.tjmicroservice.proto.GetBizOwnerResponse;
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

    /** 业务对象作者查询（供 tj-remark 的点赞通知找收件人） */
    private final IBizOwnerService bizOwnerService;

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
     * 查询业务对象（笔记 / 回答）的作者，以及内容所属课程（笔记才有）。
     *
     * <p><b>为什么"查不到"也返回 OK + userId=0，而不是返回 gRPC 错误码</b>：
     * 调用方是 tj-remark 的点赞链路，它对"查不到作者"要做的事就是跳过通知 ——
     * 这是正常的业务结果（内容被删、id 不存在），不是故障。若这里返回 NOT_FOUND，
     * 调用方就没法把"正常查不到"和"learning 服务真的挂了"区分开：前者应该安静跳过，
     * 后者才值得告警。所以 0 = "没有作者"，错误码只留给真正的异常（本方法的 catch 分支）。</p>
     *
     * <p><b>为什么要把 courseId 一起返回</b>：笔记没有独立的前端路由（{@code /learning?id=}
     * 读的是<b>课程 id</b>），"笔记被赞"的通知必须由服务端把落点翻译成笔记所属的课程，
     * 调用方才知道该跳去哪 —— 而这个信息只有 learning 的 {@code note.course_id} 有。
     * {@code courseId=0} = 未知/不适用（QA 的回答/提问没有课程归属），
     * 调用方据此<b>不设置跳转目标</b>，宁可只展示一条纯信息通知，也不拿错误的 id 去跳错页。</p>
     */
    @Override
    public void getBizOwner(GetBizOwnerRequest request, StreamObserver<GetBizOwnerResponse> responseObserver) {
        Long bizId = request.getBizId();
        String bizType = request.getBizType();
        try {
            BizOwnerDTO owner = bizOwnerService.getBizOwner(bizId, bizType);
            Long userId = owner == null ? null : owner.getUserId();
            Long courseId = owner == null ? null : owner.getCourseId();
            Long sectionId = owner == null ? null : owner.getSectionId();
            responseObserver.onNext(GetBizOwnerResponse.newBuilder()
                    // proto 的标量字段不接受 null，查不到时统一写 0（契约值，见方法注释）
                    .setUserId(userId == null ? 0L : userId)
                    .setCourseId(courseId == null ? 0L : courseId)
                    .setSectionId(sectionId == null ? 0L : sectionId)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "getBizOwner", "bizId=" + bizId + ", bizType=" + bizType, e);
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
        onError(responseObserver, method, "courseId=" + courseId, e);
    }

    /**
     * 统一失败处理（参数描述版）。
     *
     * <p>各 RPC 用来定位问题的入参不一样（courseId / bizId+bizType），
     * 但"记日志 + 转 INTERNAL"这套动作必须只有一份实现，否则以后改错误处理就要改多处。</p>
     *
     * @param paramDesc 仅用于日志的参数描述，如 {@code "bizId=1, bizType=QA"}
     */
    private void onError(StreamObserver<?> responseObserver, String method, String paramDesc, Exception e) {
        log.error("gRPC 服务端处理失败：{}, {}", method, paramDesc, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
