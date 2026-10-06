package com.tjxt.tjpromotion.Grpc;

import com.google.protobuf.Empty;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;
import com.tjxt.tjmicroservice.proto.FindDiscountSolutionRequest;
import com.tjxt.tjmicroservice.proto.FindDiscountSolutionResponse;
import com.tjxt.tjmicroservice.proto.PromotionServiceGrpc;
import com.tjxt.tjmicroservice.proto.QueryDiscountDetailByOrderRequest;
import com.tjxt.tjmicroservice.proto.QueryDiscountDetailByOrderResponse;
import com.tjxt.tjmicroservice.proto.QueryDiscountRulesRequest;
import com.tjxt.tjmicroservice.proto.QueryDiscountRulesResponse;
import com.tjxt.tjmicroservice.proto.RefundCouponRequest;
import com.tjxt.tjmicroservice.proto.WriteOffCouponRequest;
import com.tjxt.tjpromotion.Service.IDiscountService;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 促销服务 gRPC 服务端实现（PromotionService，5 个 RPC）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code PromotionServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口在 {@code promotion-service.yaml} 的 {@code spring.grpc.server.port}（约定 = HTTP 端口 + 1000，默认 11023）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code PromotionGrpcClient} 负责 proto → 业务 DTO 的转换与降级
 * （失败返回空集合/null），本类负责业务 DTO → proto，<b>不做降级</b>（失败就返回 gRPC 错误码，
 * 由调用方决定怎么兜底）。业务逻辑一律下沉到 {@link IDiscountService}/{@link IUserCouponService}，
 * 与 REST 入口（{@code UserCouponController}）共用同一套口径。</p>
 *
 * <p><b>5 个 RPC 与老项目的对应关系</b>：
 * <ol>
 *   <li>{@code FindDiscountSolution} → 老 {@code IDiscountService.findDiscountSolution(orderCourses)}
 *       （老的入参只有课程，用户券从 UserContext 取；新契约显式给 userCouponIds + rules + courses）；</li>
 *   <li>{@code QueryDiscountDetailByOrder} → 老 {@code IDiscountService.queryDiscountDetailByOrder(OrderCouponDTO)}；</li>
 *   <li>{@code WriteOffCoupon} → 老 {@code IUserCouponService.writeOffCoupon(userCouponIds)}；</li>
 *   <li>{@code RefundCoupon} → 老 {@code IUserCouponService.refundCoupon(userCouponIds)}；</li>
 *   <li>{@code QueryDiscountRules} → 老 {@code IUserCouponService.queryDiscountRules(userCouponIds)}。</li>
 * </ol>
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PromotionGrpcService extends PromotionServiceGrpc.PromotionServiceImplBase {

    private final IDiscountService discountService;

    private final IUserCouponService userCouponService;

    /** 查找最优优惠方案（结算页） */
    @Override
    public void findDiscountSolution(FindDiscountSolutionRequest request,
                                     StreamObserver<FindDiscountSolutionResponse> responseObserver) {
        List<Long> userCouponIds = request.getUserCouponIdsList();
        List<String> rules = request.getRulesList();
        List<OrderCourseDTO> courses = toBizCourses(request.getCoursesList());
        try {
            List<CouponDiscountDTO> solutions = discountService.findDiscountSolution(userCouponIds, rules, courses);
            // 老接口返回的是"所有最优方案"（按优惠金额降序），新契约只回一个：取排在最前面的那个。
            // 没有可用方案时回 0 元 + 空明细（客户端会降级成"没有可用券"）。
            CouponDiscountDTO best = CollUtils.isEmpty(solutions) ? null : solutions.get(0);
            responseObserver.onNext(toFindSolutionResponse(best, request.getCoursesList()));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "findDiscountSolution", userCouponIds, e);
        }
    }

    /** 查询订单的优惠明细（下单时，调用方指定用哪几张券） */
    @Override
    public void queryDiscountDetailByOrder(QueryDiscountDetailByOrderRequest request,
                                           StreamObserver<QueryDiscountDetailByOrderResponse> responseObserver) {
        List<Long> userCouponIds = request.getUserCouponIdsList();
        List<String> rules = request.getRulesList();
        List<OrderCourseDTO> courses = toBizCourses(request.getCoursesList());
        try {
            CouponDiscountDTO detail = discountService.queryDiscountDetailByOrder(userCouponIds, rules, courses);
            responseObserver.onNext(toQueryDetailResponse(detail, request.getCoursesList()));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryDiscountDetailByOrder", userCouponIds, e);
        }
    }

    /** 核销优惠券（下单成功） */
    @Override
    public void writeOffCoupon(WriteOffCouponRequest request, StreamObserver<Empty> responseObserver) {
        List<Long> userCouponIds = request.getUserCouponIdsList();
        try {
            if (CollUtils.isEmpty(userCouponIds)) {
                // 没传券id就等于"没有券要核销"，直接成功，避免下游生成 `IN ()` 这种非法 SQL
                responseObserver.onNext(Empty.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            userCouponService.writeOffCoupon(userCouponIds);
            responseObserver.onNext(Empty.getDefaultInstance());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "writeOffCoupon", userCouponIds, e);
        }
    }

    /** 退还优惠券（订单取消/超时/退款） */
    @Override
    public void refundCoupon(RefundCouponRequest request, StreamObserver<Empty> responseObserver) {
        List<Long> userCouponIds = request.getUserCouponIdsList();
        try {
            if (CollUtils.isEmpty(userCouponIds)) {
                responseObserver.onNext(Empty.getDefaultInstance());
                responseObserver.onCompleted();
                return;
            }
            userCouponService.refundCoupon(userCouponIds);
            responseObserver.onNext(Empty.getDefaultInstance());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "refundCoupon", userCouponIds, e);
        }
    }

    /** 查询优惠券规则（订单详情展示"优惠明细"） */
    @Override
    public void queryDiscountRules(QueryDiscountRulesRequest request,
                                   StreamObserver<QueryDiscountRulesResponse> responseObserver) {
        List<Long> userCouponIds = request.getUserCouponIdsList();
        try {
            List<String> coupons = userCouponService.queryDiscountRules(userCouponIds);
            QueryDiscountRulesResponse.Builder builder = QueryDiscountRulesResponse.newBuilder();
            if (CollUtils.isNotEmpty(coupons)) {
                builder.addAllCoupons(coupons);
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryDiscountRules", userCouponIds, e);
        }
    }

    /* ==================== 协议转换 ==================== */

    /**
     * proto 版 OrderCourseDTO 列表 → 业务版列表。
     * <p>proto3 的 repeated 字段访问器不会返回 null，这里仍复制成标准可变集合，
     * 避免下游无意中依赖 protobuf 的不可变视图类型。</p>
     */
    private List<OrderCourseDTO> toBizCourses(List<com.tjxt.tjmicroservice.proto.OrderCourseDTO> protos) {
        List<OrderCourseDTO> courses = new ArrayList<>();
        if (protos == null) {
            return courses;
        }
        for (com.tjxt.tjmicroservice.proto.OrderCourseDTO proto : protos) {
            OrderCourseDTO dto = new OrderCourseDTO();
            dto.setId(proto.getId());
            dto.setCateId(proto.getCateId());
            dto.setPrice(proto.getPrice());
            courses.add(dto);
        }
        return courses;
    }

    /**
     * 业务版优惠方案 → proto 响应。
     * <p>课程列表<b>原样回显</b>请求里的课程：响应体给 courses 是为了让调用方"算完优惠后还能拿到
     * 同一份课程口径"（老项目里这份数据一直在调用方手上），直接回显比再转一遍更不容易跑偏。</p>
     *
     * @param dto 最优方案；没有可用方案时为 null
     */
    private FindDiscountSolutionResponse toFindSolutionResponse(
            CouponDiscountDTO dto, List<com.tjxt.tjmicroservice.proto.OrderCourseDTO> courses) {
        FindDiscountSolutionResponse.Builder builder = FindDiscountSolutionResponse.newBuilder();
        if (dto != null) {
            // proto3 的 int32 不接受 null（setter 拆箱会 NPE），业务 DTO 的默认值是 0，这里再兜一次
            builder.setDiscountAmount(dto.getDiscountAmount() == null ? 0 : dto.getDiscountAmount());
            if (dto.getDiscountDetail() != null) {
                builder.putAllDiscountDetail(dto.getDiscountDetail());
            }
        }
        if (courses != null) {
            builder.addAllCourses(courses);
        }
        return builder.build();
    }

    /** 业务版优惠明细 → proto 响应（结构同上） */
    private QueryDiscountDetailByOrderResponse toQueryDetailResponse(
            CouponDiscountDTO dto, List<com.tjxt.tjmicroservice.proto.OrderCourseDTO> courses) {
        QueryDiscountDetailByOrderResponse.Builder builder = QueryDiscountDetailByOrderResponse.newBuilder();
        if (dto != null) {
            builder.setDiscountAmount(dto.getDiscountAmount() == null ? 0 : dto.getDiscountAmount());
            if (dto.getDiscountDetail() != null) {
                builder.putAllDiscountDetail(dto.getDiscountDetail());
            }
        }
        if (courses != null) {
            builder.addAllCourses(courses);
        }
        return builder.build();
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     * <p>注意：客户端的降级口径是"计算类 RPC 失败返回空/null，核销与退券失败抛业务异常"，
     * 这里统一给 INTERNAL 即可，语义由调用方决定。</p>
     *
     * @param bizKey 仅用于日志定位（用户券id列表）
     */
    private void onError(StreamObserver<?> responseObserver, String method, Object bizKey, Exception e) {
        log.error("gRPC 服务端处理失败：{}, bizKey={}", method, bizKey, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
