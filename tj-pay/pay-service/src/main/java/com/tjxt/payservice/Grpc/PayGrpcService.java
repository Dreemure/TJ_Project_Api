package com.tjxt.payservice.Grpc;

import com.tjxt.payapi.proto.ApplyPayOrderResponse;
import com.tjxt.payapi.proto.ListAllPayChannelsResponse;
import com.tjxt.payapi.proto.PayServiceGrpc;
import com.tjxt.payapi.proto.QueryPayResultRequest;
import com.tjxt.payapi.proto.QueryRefundResultRequest;
import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.paydomain.Model.Dto.PayChannelDTO;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Service.IPayChannelService;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Service.IRefundOrderService;
import com.tjxt.tjcommon.Utils.BeanUtils;
import io.grpc.Status;
import io.grpc.stub.StreamObserver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * 支付服务 gRPC 服务端实现（{@code PayService}）。
 *
 * <p><b>注册方式</b>：继承生成类的 {@code PayServiceImplBase}（它实现了 {@code BindableService}），
 * 加 Spring 的 {@code @Service} 让组件扫描收进来即可 —— Spring gRPC 会把容器里所有
 * {@code BindableService} Bean 绑定到 gRPC 服务端，不需要额外注册代码。
 * 端口见 {@code docker/nacos/pay-service.yaml} 的 {@code spring.grpc.server.port}
 * （本项目约定 = HTTP 端口 + 1000，即 11019）。</p>
 *
 * <p><b>与客户端的分工</b>：{@code PayGrpcClient}（pay-api）负责 proto → 业务 DTO 的转换与降级；
 * 本类负责业务 DTO → proto，<b>不做降级</b>（失败返回 {@code Status.INTERNAL}，由调用方决定兜底）。
 * 这与 tj-user 的 {@code Grpc/UserGrpcService} 写法一致。</p>
 *
 * <p><b>本类只做协议转换</b>：5 个 RPC 与老项目 Feign 接口
 * {@code com.tianji.pay.sdk.client.PayClient} 的 5 个方法一一对应，业务逻辑一律下沉到
 * {@link IPayOrderService}/{@link IRefundOrderService}/{@link IPayChannelService}，
 * 这样 REST 入口与 gRPC 入口共用同一套逻辑，不会跑出两套口径。</p>
 *
 * <h3>两个必须遵守的约定</h3>
 * <ol>
 *   <li><b>{@code status} 不写 0</b>：proto3 的 int32 没有 presence，客户端把
 *       {@code status == 0} 当成"服务端没有返回有效结果"并降级返回 null，
 *       因此业务 DTO 的状态只允许 1/2/3（业务层已在 {@code queryPayResult}/
 *       {@code applyRefund}/{@code queryRefundResult} 里保证）。
 *       唯一"故意"出现 0 的地方是"查不到退款单"：业务层用 {@code null} 表达该语义，
 *       本类转成 {@code getDefaultInstance()}（status=0），正是客户端期望的降级信号。</li>
 *   <li><b>时间按本机时区（{@code ZoneId.systemDefault()}）转 {@code Timestamp}</b>：
 *       {@code pay_order.pay_success_time} 等列存的是北京时间，
 *       {@code PayGrpcClient} 侧同样按 {@code systemDefault()} 还原
 *       （它原来按 UTC 解释，会把 trade 的 {@code order.pay_time} 记早 8 小时，已修正）。
 *       两端必须使用同一时区口径，否则会出现 8 小时偏移。</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayGrpcService extends PayServiceGrpc.PayServiceImplBase {

    private final IPayOrderService payOrderService;

    private final IRefundOrderService refundOrderService;

    private final IPayChannelService channelService;

    /**
     * 查询支付渠道列表（收银台展示可用渠道）。
     */
    @Override
    public void listAllPayChannels(com.google.protobuf.Empty request,
                                   StreamObserver<ListAllPayChannelsResponse> responseObserver) {
        try {
            // 与 REST 入口一致：实体 → DTO（不把审计字段（creater/updater）带出去）
            List<PayChannelDTO> channels = BeanUtils.copyList(channelService.list(), PayChannelDTO.class);
            ListAllPayChannelsResponse.Builder builder = ListAllPayChannelsResponse.newBuilder();
            if (channels != null) {
                for (PayChannelDTO channel : channels) {
                    builder.addChannels(toProtoPayChannel(channel));
                }
            }
            responseObserver.onNext(builder.build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "listAllPayChannels", null, e);
        }
    }

    /**
     * 扫码支付申请支付单，返回支付链接（前端据此生成二维码）。
     * <p>注意：能申请成功的前提由业务层保证（只支持扫码支付、渠道实现存在等），
     * 本类不做业务判断 —— 与老 Feign 入口经 Controller 校验后的效果一致。</p>
     */
    @Override
    public void applyPayOrder(com.tjxt.payapi.proto.PayApplyDTO request,
                              StreamObserver<ApplyPayOrderResponse> responseObserver) {
        try {
            String payUrl = payOrderService.applyPayOrder(toBizPayApply(request));
            responseObserver.onNext(ApplyPayOrderResponse.newBuilder()
                    // proto3 的 string 没有 presence：空串在客户端会被归一成 null（表示失败），
                    // 语义与"没拿到支付链接"一致，因此这里不做特殊处理
                    .setPayUrl(payUrl == null ? "" : payUrl)
                    .build());
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "applyPayOrder", request.getBizOrderNo(), e);
        }
    }

    /**
     * 根据业务端订单id查询支付结果。
     */
    @Override
    public void queryPayResult(QueryPayResultRequest request,
                               StreamObserver<com.tjxt.payapi.proto.PayResultDTO> responseObserver) {
        Long bizOrderId = request.getBizOrderId();
        try {
            responseObserver.onNext(toProtoPayResult(payOrderService.queryPayResult(bizOrderId)));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryPayResult", bizOrderId, e);
        }
    }

    /**
     * 申请退款。
     */
    @Override
    public void applyRefund(com.tjxt.payapi.proto.RefundApplyDTO request,
                            StreamObserver<com.tjxt.payapi.proto.RefundResultDTO> responseObserver) {
        try {
            RefundResultDTO result = refundOrderService.applyRefund(toBizRefundApply(request));
            responseObserver.onNext(toProtoRefundResult(result));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "applyRefund", request.getBizRefundOrderNo(), e);
        }
    }

    /**
     * 查询退款结果。
     */
    @Override
    public void queryRefundResult(QueryRefundResultRequest request,
                                  StreamObserver<com.tjxt.payapi.proto.RefundResultDTO> responseObserver) {
        Long bizRefundOrderId = request.getBizRefundOrderId();
        try {
            // 业务层查不到退款单时返回 null → 转成 getDefaultInstance()（status=0），
            // 客户端据此降级为 null，与老 Feign 返回 null 的语义一致
            responseObserver.onNext(toProtoRefundResult(refundOrderService.queryRefundResult(bizRefundOrderId)));
            responseObserver.onCompleted();
        } catch (Exception e) {
            onError(responseObserver, "queryRefundResult", bizRefundOrderId, e);
        }
    }

    /* ==================== 协议转换 ==================== */
    /* proto 版与业务版有一批同名类（PayApplyDTO / PayChannelDTO / PayResultDTO / RefundApplyDTO /
       RefundResultDTO），沿用 PayGrpcClient、UserGrpcService 的约定：
       业务版用 import 短名，proto 版一律使用全限定名，避免看错类型。 */

    /**
     * proto 版 PayApplyDTO → 业务版 PayApplyDTO。
     */
    private PayApplyDTO toBizPayApply(com.tjxt.payapi.proto.PayApplyDTO proto) {
        if (proto == null) {
            return null;
        }
        return PayApplyDTO.builder()
                .bizOrderNo(proto.getBizOrderNo())
                .bizUserId(proto.getBizUserId())
                .amount(proto.getAmount())
                .payChannelCode(proto.getPayChannelCode())
                .payType(proto.getPayType())
                .orderInfo(proto.getOrderInfo())
                .build();
    }

    /**
     * proto 版 RefundApplyDTO → 业务版 RefundApplyDTO。
     */
    private RefundApplyDTO toBizRefundApply(com.tjxt.payapi.proto.RefundApplyDTO proto) {
        if (proto == null) {
            return null;
        }
        return RefundApplyDTO.builder()
                .bizOrderNo(proto.getBizOrderNo())
                .bizRefundOrderNo(proto.getBizRefundOrderNo())
                .refundAmount(proto.getRefundAmount())
                .build();
    }

    /**
     * 业务版 PayChannelDTO → proto 版 PayChannelDTO。
     * <p>proto3 的标量字段不接受 null（setter 传 null 会拆箱 NPE），逐个兜底。</p>
     */
    private com.tjxt.payapi.proto.PayChannelDTO toProtoPayChannel(PayChannelDTO dto) {
        if (dto == null) {
            return com.tjxt.payapi.proto.PayChannelDTO.getDefaultInstance();
        }
        return com.tjxt.payapi.proto.PayChannelDTO.newBuilder()
                .setId(dto.getId() == null ? 0L : dto.getId())
                .setName(dto.getName() == null ? "" : dto.getName())
                .setChannelCode(dto.getChannelCode() == null ? "" : dto.getChannelCode())
                .setChannelPriority(dto.getChannelPriority() == null ? 0 : dto.getChannelPriority())
                .setChannelIcon(dto.getChannelIcon() == null ? "" : dto.getChannelIcon())
                .setStatus(dto.getStatus() == null ? 0 : dto.getStatus())
                .build();
    }

    /**
     * 业务版 PayResultDTO → proto 版 PayResultDTO。
     * <p>{@code status} 由业务层保证是 1/2/3（0 是"无有效结果"的保留值）。</p>
     */
    private com.tjxt.payapi.proto.PayResultDTO toProtoPayResult(PayResultDTO dto) {
        if (dto == null) {
            return com.tjxt.payapi.proto.PayResultDTO.getDefaultInstance();
        }
        com.tjxt.payapi.proto.PayResultDTO.Builder builder = com.tjxt.payapi.proto.PayResultDTO.newBuilder()
                .setStatus(dto.getStatus())
                .setMsg(dto.getMsg() == null ? "" : dto.getMsg())
                .setBizOrderId(dto.getBizOrderId() == null ? 0L : dto.getBizOrderId())
                .setPayOrderNo(dto.getPayOrderNo() == null ? 0L : dto.getPayOrderNo())
                .setPayChannel(dto.getPayChannel() == null ? "" : dto.getPayChannel());
        // 未支付成功时没有时间，此时不设置该字段（客户端用 hasSuccessTime() 判断）
        com.google.protobuf.Timestamp successTime = toTimestamp(dto.getSuccessTime());
        if (successTime != null) {
            builder.setSuccessTime(successTime);
        }
        return builder.build();
    }

    /**
     * 业务版 RefundResultDTO → proto 版 RefundResultDTO。
     * <p>{@code status} 由业务层保证是 1/2/3；入参为 null 表示"查不到退款单"，
     * 返回默认实例（status=0），客户端会据此降级为 null —— 这是约定的信号，不是漏洞。</p>
     */
    private com.tjxt.payapi.proto.RefundResultDTO toProtoRefundResult(RefundResultDTO dto) {
        if (dto == null) {
            return com.tjxt.payapi.proto.RefundResultDTO.getDefaultInstance();
        }
        return com.tjxt.payapi.proto.RefundResultDTO.newBuilder()
                .setStatus(dto.getStatus())
                .setMsg(dto.getMsg() == null ? "" : dto.getMsg())
                .setBizPayOrderId(dto.getBizPayOrderId() == null ? 0L : dto.getBizPayOrderId())
                .setBizRefundOrderId(dto.getBizRefundOrderId() == null ? 0L : dto.getBizRefundOrderId())
                .setPayOrderNo(dto.getPayOrderNo() == null ? 0L : dto.getPayOrderNo())
                .setRefundOrderNo(dto.getRefundOrderNo() == null ? 0L : dto.getRefundOrderNo())
                .setPayChannel(dto.getPayChannel() == null ? "" : dto.getPayChannel())
                .setRefundChannel(dto.getRefundChannel() == null ? "" : dto.getRefundChannel())
                .build();
    }

    /**
     * {@link LocalDateTime} → proto {@code Timestamp}。
     *
     * <p><b>为什么用 {@code ZoneId.systemDefault()} 而不是 UTC</b>：业务 DTO 里的时间
     * 来自 MySQL 的 {@code datetime} 列（本项目数据源时区为 {@code Asia/Shanghai}，存的就是北京时间），
     * 而 {@code PayGrpcClient} 侧也按 {@code systemDefault()} 还原为 {@code LocalDateTime}
     * （与 tj-user 的 {@code UserGrpcService} 口径一致）。两端用同一时区做"墙钟时间 ↔ 时刻"换算，
     * 端到端不会产生偏移；若一端用 UTC，就会整体差 8 小时。</p>
     *
     * @param time 业务时间，可为 null（未支付成功）
     * @return proto 时间戳；入参为 null 时返回 null（调用方不设置该字段）
     */
    private static com.google.protobuf.Timestamp toTimestamp(LocalDateTime time) {
        if (time == null) {
            return null;
        }
        Instant instant = time.atZone(ZoneId.systemDefault()).toInstant();
        return com.google.protobuf.Timestamp.newBuilder()
                .setSeconds(instant.getEpochSecond())
                .setNanos(instant.getNano())
                .build();
    }

    /**
     * 统一的失败处理：记录日志并把异常转成 gRPC 的 INTERNAL 状态返回。
     *
     * <p>与 {@code UserGrpcService} 一致：业务异常（{@code BadRequestException}/
     * {@code BizIllegalException} 等）也统一转 INTERNAL —— 客户端 {@code PayGrpcClient}
     * 对任何 gRPC 异常都降级返回 null/空集合，这里只保证"调用方一定拿得到失败信号"，
     * 不在这里做降级（降级是客户端的职责）。</p>
     *
     * @param bizKey 仅用于日志定位（业务订单号/支付单号等）
     */
    private void onError(StreamObserver<?> responseObserver, String method, Object bizKey, Exception e) {
        log.error("gRPC 服务端处理失败：{}, bizKey={}", method, bizKey, e);
        responseObserver.onError(Status.INTERNAL
                .withDescription(method + " 处理失败：" + e.getMessage())
                .withCause(e)
                .asRuntimeException());
    }
}
