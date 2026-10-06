package com.tjxt.tjtrade.Grpc;

import com.tjxt.tjmicroservice.Model.Dto.Course.CoursePurchaseInfoDTO;
import com.tjxt.tjmicroservice.proto.CheckMyLessonRequest;
import com.tjxt.tjmicroservice.proto.CheckMyLessonResponse;
import com.tjxt.tjmicroservice.proto.CountEnrollCourseOfStudentRequest;
import com.tjxt.tjmicroservice.proto.CountEnrollCourseOfStudentResponse;
import com.tjxt.tjmicroservice.proto.CountEnrollNumOfCourseRequest;
import com.tjxt.tjmicroservice.proto.CountEnrollNumOfCourseResponse;
import com.tjxt.tjmicroservice.proto.GetPurchaseInfoOfCourseRequest;
import com.tjxt.tjmicroservice.proto.TradeServiceGrpc;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 交易服务 gRPC 服务端实现（{@code TradeService}，契约见
 * {@code tj-microservice-sdk/src/main/proto/TradeService.proto}）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code TradeServiceGrpc.TradeServiceImplBase}
 * （它实现了 {@code BindableService}），加 Spring 的 {@code @Service} 让组件扫描收进来即可 ——
 * Spring gRPC 会把容器里所有 {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外的注册代码。
 * 端口在 {@code trade-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000，默认 11020）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code TradeGrpcClient} 负责 proto → 业务 DTO 的转换与降级，
 * 本类负责业务 DTO → proto，<b>不做降级</b>（失败返回 gRPC 错误码，由调用方决定怎么兜底）。</p>
 *
 * <p><b>这 4 个 RPC 是老项目 {@code TradeClient}（Feign）4 个方法的等价物</b>，
 * 业务逻辑一律下沉到 {@link IOrderDetailService}，本类只做协议转换：</p>
 * <table border="1">
 *     <caption>RPC 与老接口的对应关系</caption>
 *     <tr><th>RPC</th><th>老 Feign 接口</th><th>业务方法</th></tr>
 *     <tr><td>CountEnrollNumOfCourse</td><td>GET /order-details/enrollNum</td><td>countEnrollNumOfCourse</td></tr>
 *     <tr><td>CountEnrollCourseOfStudent</td><td>GET /order-details/enrollCourse</td><td>countEnrollCourseOfStudent</td></tr>
 *     <tr><td>CheckMyLesson</td><td>GET /order-details/course/{id}</td><td>checkCourseOrderInfo</td></tr>
 *     <tr><td>GetPurchaseInfoOfCourse</td><td>GET /order-details/purchaseInfo</td><td>getPurchaseInfoOfCourse</td></tr>
 * </table>
 *
 * <p><b>调用方</b>：{@code CountEnrollCourseOfStudent} 已被 <b>tj-user 的学员分页</b>使用
 * （{@code StudentServiceImpl#queryStudentPage}，已上线）；{@code CountEnrollNumOfCourse}
 * 与 {@code GetPurchaseInfoOfCourse} 由 tj-course 的课程列表/详情使用；
 * {@code CheckMyLesson} 由 tj-learning 的"能否播放"校验使用 —— 它依赖 gRPC 透传的
 * 登录用户（{@code UserRelayServerInterceptor} 写入 {@code UserContext}）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TradeGrpcService extends TradeServiceGrpc.TradeServiceImplBase {

    private final IOrderDetailService detailService;

    /**
     * 批量统计课程的报名人数。
     * <p>入参空列表直接返回空 map（不发 SQL，避免 {@code IN ()} 语法错误）。</p>
     */
    @Override
    public void countEnrollNumOfCourse(CountEnrollNumOfCourseRequest request,
                                       StreamObserver<CountEnrollNumOfCourseResponse> responseObserver) {
        List<Long> courseIdList = request.getCourseIdListList();
        try {
            Map<Long, Integer> enrollNum = detailService.countEnrollNumOfCourse(courseIdList);
            CountEnrollNumOfCourseResponse.Builder builder = CountEnrollNumOfCourseResponse.newBuilder();
            if (enrollNum != null && !enrollNum.isEmpty()) {
                // proto 的 map<int64,int32> 不接受 null key/value，这里的 value 来自 COUNT() 不会为 null
                builder.putAllEnrollNum(enrollNum);
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "countEnrollNumOfCourse", courseIdList, e);
        }
    }

    /**
     * 批量统计学员报名的课程数量。
     * <p><b>这条 RPC 的调用方（tj-user 学员分页）已经上线，务必保证正确</b>：
     * 返回 map 的 key 是学员id、value 是课程数；没有报名记录的学员<b>不会</b>出现在 map 里，
     * 调用方取不到值是正常的（客户端 {@code TradeGrpcClient} 也只做 null 兜底）。</p>
     */
    @Override
    public void countEnrollCourseOfStudent(CountEnrollCourseOfStudentRequest request,
                                           StreamObserver<CountEnrollCourseOfStudentResponse> responseObserver) {
        List<Long> studentIds = request.getStudentIdsList();
        try {
            Map<Long, Integer> enrollCourse = detailService.countEnrollCourseOfStudent(studentIds);
            CountEnrollCourseOfStudentResponse.Builder builder = CountEnrollCourseOfStudentResponse.newBuilder();
            if (enrollCourse != null && !enrollCourse.isEmpty()) {
                builder.putAllEnrollCourse(enrollCourse);
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "countEnrollCourseOfStudent", studentIds, e);
        }
    }

    /**
     * 判断<b>当前登录用户</b>是否已购买指定课程（且未过期）。
     * <p>登录用户通过 gRPC metadata 透传，由 {@code UserRelayServerInterceptor} 写入
     * {@code com.tjxt.tjcommon.Utils.UserContext}；没有用户信息时按"未购买"返回 false。</p>
     */
    @Override
    public void checkMyLesson(CheckMyLessonRequest request,
                              StreamObserver<CheckMyLessonResponse> responseObserver) {
        Long courseId = request.getId();
        try {
            Boolean valid = detailService.checkCourseOrderInfo(courseId);
            responseObserver.onNext(CheckMyLessonResponse.newBuilder()
                    .setValid(Boolean.TRUE.equals(valid))
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "checkMyLesson", courseId, e);
        }
    }

    /**
     * 获取课程的购买统计信息（报名人数、退款人数、实付总额）。
     * <p>proto 与业务层有两个同名不同包的 {@code CoursePurchaseInfoDTO}：
     * 业务版用 import，proto 版一律用全限定名引用（与 {@code UserGrpcService} 的约定一致）。</p>
     */
    @Override
    public void getPurchaseInfoOfCourse(GetPurchaseInfoOfCourseRequest request,
                                        StreamObserver<com.tjxt.tjmicroservice.proto.CoursePurchaseInfoDTO> responseObserver) {
        Long courseId = request.getCourseId();
        try {
            CoursePurchaseInfoDTO info = detailService.getPurchaseInfoOfCourse(courseId);
            responseObserver.onNext(toProtoPurchaseInfo(info));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "getPurchaseInfoOfCourse", courseId, e);
        }
    }

    /* ==================== 协议转换 ==================== */

    /**
     * 业务版 {@link CoursePurchaseInfoDTO} → proto 版。
     * <p>proto3 的标量字段不接受 null（setter 传 null 会拆箱 NPE），逐个兜底为 0。</p>
     */
    private com.tjxt.tjmicroservice.proto.CoursePurchaseInfoDTO toProtoPurchaseInfo(CoursePurchaseInfoDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.CoursePurchaseInfoDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.CoursePurchaseInfoDTO.newBuilder()
                .setEnrollNum(dto.getEnrollNum() == null ? 0 : dto.getEnrollNum())
                .setRefundNum(dto.getRefundNum() == null ? 0 : dto.getRefundNum())
                .setRealPayAmount(dto.getRealPayAmount() == null ? 0 : dto.getRealPayAmount())
                .build();
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     * <p>与 {@code UserGrpcService} 保持一致：本类不做降级，降级由客户端
     * {@code TradeGrpcClient} 统一负责（返回空 map / false / 空对象）。</p>
     *
     * @param bizKey 仅用于日志定位（课程id列表 / 学员id列表 / 课程id）
     */
    private void onError(StreamObserver<?> responseObserver, String method, Object bizKey, Exception e) {
        log.error("gRPC 服务端处理失败：{}, bizKey={}", method, bizKey, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
