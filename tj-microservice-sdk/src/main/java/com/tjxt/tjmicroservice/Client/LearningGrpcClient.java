package com.tjxt.tjmicroservice.Client;


import com.tjxt.tjmicroservice.Model.Dto.Learning.BizOwnerDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningLessonDTO;
import com.tjxt.tjmicroservice.Model.Dto.Leanring.LearningRecordDTO;
import com.tjxt.tjmicroservice.proto.CountLearningLessonByCourseRequest;
import com.tjxt.tjmicroservice.proto.GetBizOwnerRequest;
import com.tjxt.tjmicroservice.proto.IsLessonValidRequest;
import com.tjxt.tjmicroservice.proto.LearningServiceGrpc;
import com.tjxt.tjmicroservice.proto.QueryLearningRecordByCourseRequest;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.List;

//编译命令：mvn clean compile

/**
 * 学习服务 gRPC 客户端封装。
 * 职责：通过 Spring Boot 4.1 gRPC Starter 注入 Stub，调用 LearningService，
 *       将 proto 对象转换为业务 DTO，并内聚降级逻辑（失败返回默认值）。
 */
@Slf4j
@RequiredArgsConstructor
public class LearningGrpcClient {

    /**
     * 自动注入 Stub。
     * 值 "learning-service" 对应 application.yml 中 spring.grpc.client.channels.learning-service 配置。
     */
    private final LearningServiceGrpc.LearningServiceBlockingV2Stub stub;

    /**
     * 统计课程的学习课表数量。
     * <p>调用失败时降级返回 0。
     *
     * @param courseId 课程id
     * @return 学习课表数量；异常时返回 0
     */
    public Integer countLearningLessonByCourse(Long courseId) {
        try {
            var request = CountLearningLessonByCourseRequest.newBuilder()
                    .setCourseId(courseId)
                    .build();
            return stub.countLearningLessonByCourse(request).getCount();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询学习服务异常：countLearningLessonByCourse, courseId={}", courseId, e);
            return 0;
        }
    }

    /**
     * 判断课程学习是否有效。
     * <p>调用失败时降级返回 null。
     *
     * @param courseId 课程id
     * @return 有效的课表id；异常时返回 null
     */
    public Long isLessonValid(Long courseId) {
        try {
            var request = IsLessonValidRequest.newBuilder()
                    .setCourseId(courseId)
                    .build();
            return stub.isLessonValid(request).getLessonId();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询学习服务异常：isLessonValid, courseId={}", courseId, e);
            return null;
        }
    }

    /**
     * 根据课程id查询学习记录。
     * <p>调用失败时降级返回 null。
     *
     * @param courseId 课程id
     * @return 学习课表进度信息；异常时返回 null
     */
    public LearningLessonDTO queryLearningRecordByCourse(Long courseId) {
        try {
            var request = QueryLearningRecordByCourseRequest.newBuilder()
                    .setCourseId(courseId)
                    .build();
            var protoResponse = stub.queryLearningRecordByCourse(request);
            return convertToBizDTO(protoResponse);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询学习服务异常：queryLearningRecordByCourse, courseId={}", courseId, e);
            return null;
        }
    }

    /**
     * 查询内容作者和课程落点，供点赞通知使用。
     * <p>参数缺失、查不到或 RPC 失败时返回 userId=0、courseId=0 的对象，不返回 null。
     *
     * @param bizId   业务对象id（笔记id / 回答id）
     * @param bizType 业务类型（{@code LikeBizType.NOTE} / {@code LikeBizType.QA}），<b>必传</b>
     * @return 归属信息（作者id + 所属课程id）；参数缺失、查不到或调用失败时返回
     *         {@code userId=0, courseId=0} 的空对象，<b>永不为 null</b>
     */
    public BizOwnerDTO getBizOwner(Long bizId, String bizType) {
        // 缺 bizType 直接返回空对象而不发 RPC：服务端要按类型决定查 note 还是 interaction_reply，
        // 没有类型它也只能返回 0（并打一条 warn），这里先拦一道省掉一次注定为空的往返。
        if (bizId == null || bizId <= 0 || bizType == null || bizType.isBlank()) {
            log.warn("查询业务对象作者缺少参数（bizId/bizType 必传），已返回 userId=0/courseId=0 而不发 RPC：bizId={}, bizType={}",
                    bizId, bizType);
            return noOwner();
        }
        try {
            var request = GetBizOwnerRequest.newBuilder()
                    .setBizId(bizId)
                    // proto3 的 string 不能为 null（builder 会抛 NPE）；走到这里 bizType 已保证非空白
                    .setBizType(bizType)
                    .build();
            var response = stub.getBizOwner(request);
            // proto 的标量字段不会是 null（缺省即 0），这里直接取；0 的含义见方法注释
            return new BizOwnerDTO(response.getUserId(), response.getCourseId(), response.getSectionId());
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询学习服务异常：getBizOwner, bizId={}, bizType={}", bizId, bizType, e);
            return noOwner();
        }
    }

    /**
     * "没查到人 / 没查到课程"的降级值（userId=0, courseId=0，见 {@link #getBizOwner} 的注释）。
     * 统一在这一处构造，避免将来多一个字段就要改遍所有返回点、漏掉一个就返回 null。
     */
    private BizOwnerDTO noOwner() {
        return new BizOwnerDTO(0L, 0L);
    }


    /**
     * 将 proto 的 LearningLessonDTO 转换为业务版 LearningLessonDTO。
     * <p>两个类同名不同包，proto 版用全限定名引用。
     *
     * @param proto proto 版的响应对象
     * @return 业务版 DTO；参数为 null 时返回 null
     */
    private LearningLessonDTO convertToBizDTO(
            com.tjxt.tjmicroservice.proto.LearningLessonDTO proto) {
        if (proto == null) {
            return null;
        }
        var dto = new LearningLessonDTO();
        dto.setId(proto.getId());
        dto.setLatestSectionId(proto.getLatestSectionId());
        dto.setRecords(convertRecords(proto.getRecordsList()));
        return dto;
    }

    /**
     * 批量转换学习记录。
     *
     * @param protoRecords proto 版的学习记录列表
     * @return 业务版学习记录列表
     */
    private List<LearningRecordDTO> convertRecords(
            List<com.tjxt.tjmicroservice.proto.LearningRecordDTO> protoRecords) {
        return protoRecords.stream().map(proto -> {
            var record = new LearningRecordDTO();
            record.setSectionId(proto.getSectionId());
            record.setMoment(proto.getMoment());
            record.setFinished(proto.getFinished());
            return record;
        }).toList();
    }
}
