package com.tjxt.tjmicroservice.Client;

import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.util.Collections;
import java.util.List;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;
import com.tjxt.tjmicroservice.proto.FindDiscountSolutionRequest;
import com.tjxt.tjmicroservice.proto.FindDiscountSolutionResponse;
import com.tjxt.tjmicroservice.proto.PromotionServiceGrpc;
import com.tjxt.tjmicroservice.proto.QueryDiscountDetailByOrderRequest;
import com.tjxt.tjmicroservice.proto.QueryDiscountDetailByOrderResponse;
import com.tjxt.tjmicroservice.proto.QueryDiscountRulesRequest;
import com.tjxt.tjmicroservice.proto.RefundCouponRequest;
import com.tjxt.tjmicroservice.proto.WriteOffCouponRequest;

/**
 * 促销服务 gRPC 客户端封装。
 * 职责：通过 Spring Boot gRPC Starter 注入 Stub，调用 PromotionService，
 *       将 proto 对象转换为业务 DTO，并内聚降级逻辑（失败返回默认值）。
 */
@Slf4j
@RequiredArgsConstructor
public class PromotionGrpcClient {

    /**
     * 自动注入 Stub。
     * 对应 application.yml 中 spring.grpc.client.channels.* 的通道配置。
     */
    private final PromotionServiceGrpc.PromotionServiceBlockingV2Stub stub;

    // ==================== 业务方法 ====================

    /**
     * 查找优惠方案。
     * 调用失败时降级返回空列表。
     *
     * @param userCouponIds 用户优惠券id列表
     * @param rules         优惠券规则
     * @param courses       订单中的课程列表（算优惠必需，缺失会算不出按课程的优惠明细）
     * @return 优惠方案列表；异常时返回空列表
     */
    public List<CouponDiscountDTO> findDiscountSolution(List<Long> userCouponIds, List<String> rules,
                                                        List<OrderCourseDTO> courses) {
        try {
            var builder = FindDiscountSolutionRequest.newBuilder()
                    .addAllUserCouponIds(userCouponIds == null ? List.of() : userCouponIds)
                    .addAllRules(rules == null ? List.of() : rules);
            if (courses != null) {
                for (OrderCourseDTO course : courses) {
                    builder.addCourses(toProtoOrderCourse(course));
                }
            }
            var response = stub.findDiscountSolution(builder.build());
            return List.of(convertFromFindSolution(response));
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询促销服务异常：findDiscountSolution, userCouponIds={}", userCouponIds, e);
            return Collections.emptyList();
        }
    }

    /**
     * 查询订单的优惠明细。
     * 调用失败时降级返回 null。
     *
     * @param userCouponIds 用户优惠券id列表
     * @param rules         优惠券规则
     * @param courses       订单中的课程列表（算优惠必需）
     * @return 优惠明细；异常时返回 null
     */
    public CouponDiscountDTO queryDiscountDetailByOrder(List<Long> userCouponIds, List<String> rules,
                                                        List<OrderCourseDTO> courses) {
        try {
            var builder = QueryDiscountDetailByOrderRequest.newBuilder()
                    .addAllUserCouponIds(userCouponIds == null ? List.of() : userCouponIds)
                    .addAllRules(rules == null ? List.of() : rules);
            if (courses != null) {
                for (OrderCourseDTO course : courses) {
                    builder.addCourses(toProtoOrderCourse(course));
                }
            }
            var response = stub.queryDiscountDetailByOrder(builder.build());
            return convertFromQueryDetail(response);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询促销服务异常：queryDiscountDetailByOrder, userCouponIds={}", userCouponIds, e);
            return null;
        }
    }

    /**
     * 核销优惠券。
     * 调用失败时抛出业务异常。
     *
     * @param userCouponIds 待核销的优惠券id列表
     */
    public void writeOffCoupon(List<Long> userCouponIds) {
        try {
            var request = WriteOffCouponRequest.newBuilder()
                    .addAllUserCouponIds(userCouponIds == null ? List.of() : userCouponIds)
                    .build();
            stub.writeOffCoupon(request);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("核销优惠券异常：userCouponIds={}", userCouponIds, e);
            throw new BizIllegalException(500, "核销优惠券异常", e);
        }
    }

    /**
     * 退还优惠券。
     * 调用失败时抛出业务异常。
     *
     * @param userCouponIds 待退还的优惠券id列表
     */
    public void refundCoupon(List<Long> userCouponIds) {
        try {
            var request = RefundCouponRequest.newBuilder()
                    .addAllUserCouponIds(userCouponIds == null ? List.of() : userCouponIds)
                    .build();
            stub.refundCoupon(request);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("退还优惠券异常：userCouponIds={}", userCouponIds, e);
            throw new BizIllegalException(500, "退还优惠券异常", e);
        }
    }

    /**
     * 查询优惠券规则。
     * 调用失败时降级返回空列表。
     *
     * @param userCouponIds 用户优惠券id列表
     * @return 优惠券规则列表；异常时返回空列表
     */
    public List<String> queryDiscountRules(List<Long> userCouponIds) {
        try {
            var request = QueryDiscountRulesRequest.newBuilder()
                    .addAllUserCouponIds(userCouponIds == null ? List.of() : userCouponIds)
                    .build();
            return stub.queryDiscountRules(request).getCouponsList();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("查询促销服务异常：queryDiscountRules, userCouponIds={}", userCouponIds, e);
            return Collections.emptyList();
        }
    }


    /**
     * 将 proto 的 FindDiscountSolutionResponse 转换为业务版 CouponDiscountDTO。
     */
    private CouponDiscountDTO convertFromFindSolution(FindDiscountSolutionResponse proto) {
        if (proto == null) {
            return null;
        }
        var dto = new CouponDiscountDTO();
        dto.setDiscountAmount(proto.getDiscountAmount());
        dto.setDiscountDetail(proto.getDiscountDetailMap());
        return dto;
    }

    /**
     * 将 proto 的 QueryDiscountDetailByOrderResponse 转换为业务版 CouponDiscountDTO。
     */
    private CouponDiscountDTO convertFromQueryDetail(QueryDiscountDetailByOrderResponse proto) {
        if (proto == null) {
            return null;
        }
        var dto = new CouponDiscountDTO();
        dto.setDiscountAmount(proto.getDiscountAmount());
        dto.setDiscountDetail(proto.getDiscountDetailMap());
        return dto;
    }

    /**
     * 将 proto 的 OrderCourseDTO 转换为业务版 OrderCourseDTO。
     * 两个类同名不同包，proto 版用全限定名引用。
     * 注意：proto 生成的类不能用 new 直接构造，业务 DTO 用 new 构造。
     *
     * @param proto proto 版课程对象
     * @return 业务版课程对象；参数为 null 时返回 null
     */
    private OrderCourseDTO convertOrderCourse(
            com.tjxt.tjmicroservice.proto.OrderCourseDTO proto) {
        if (proto == null) {
            return null;
        }
        var dto = new OrderCourseDTO();
        dto.setId(proto.getId());
        dto.setCateId(proto.getCateId());
        dto.setPrice(proto.getPrice());
        return dto;
    }

    /**
     * 业务版 OrderCourseDTO → proto 版 OrderCourseDTO（{@link #convertOrderCourse} 的反向转换）。
     * <p>proto3 的标量不接受 null，缺失值按 0 处理；调用方保证课程列表非空即可。</p>
     */
    private com.tjxt.tjmicroservice.proto.OrderCourseDTO toProtoOrderCourse(OrderCourseDTO dto) {
        if (dto == null) {
            return com.tjxt.tjmicroservice.proto.OrderCourseDTO.getDefaultInstance();
        }
        return com.tjxt.tjmicroservice.proto.OrderCourseDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setCateId(dto.getCateId() == null ? 0L : dto.getCateId())
                .setPrice(dto.getPrice() == null ? 0 : dto.getPrice())
                .build();
    }
}
