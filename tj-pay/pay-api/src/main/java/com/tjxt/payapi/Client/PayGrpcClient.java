package com.tjxt.payapi.Client;

import com.tjxt.payapi.proto.PayServiceGrpc;
import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.paydomain.Model.Dto.PayChannelDTO;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import io.grpc.StatusException;
import io.grpc.StatusRuntimeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Collections;
import java.util.List;

/**
 * 支付服务 gRPC 客户端封装。
 *
 * <p>职责：注入 {@link PayServiceGrpc.PayServiceBlockingV2Stub}，调用 PayService，
 * 把 proto 对象转换成 {@code pay-domain} 的业务 DTO，并把降级逻辑内聚在这里
 * ——业务方只关心"支付成功没有"，不该被迫 try/catch gRPC 传输异常。</p>
 *
 * <p><b>为什么 Stub 类型是 BlockingV2Stub</b>：它是 grpc-java 生成的新阻塞式 Stub，
 * 四种 RPC 形态都支持；老的 {@code BlockingStub} 只支持 unary/server-streaming。
 * 本项目 proto 全是 unary，两者方法签名一致，但新代码统一用 V2（与 message-api、
 * tj-microservice-sdk 保持一致）。</p>
 *
 * <p><b>为什么要 catch 两种异常</b>：V2 Stub 抛的是 <b>checked 的
 * {@link StatusException}</b>，而底层 Channel 在部分路径上仍会冒
 * {@link StatusRuntimeException}（unchecked）。只 catch 前者会让 unchecked 异常穿透到
 * 业务代码，降级形同虚设，所以两个都兜住。</p>
 *
 * <p><b>降级语义（照 UserGrpcClient 的风格）</b>：调用失败不抛异常，
 * 查询类返回 null / 空集合，申请支付单返回 null。支付是同步链路，
 * 让调用方拿到"没有结果"比让整条链路抛异常更容易做统一兜底（例如走本地补单/重试）。</p>
 */
@Slf4j
@RequiredArgsConstructor
public class PayGrpcClient {

    /**
     * 由 {@code @ImportGrpcClients(target = "pay-service")} 按通道名注入，
     * 目标地址来自配置中心（spring.grpc.client.channel.pay-service.target）。
     */
    private final PayServiceGrpc.PayServiceBlockingV2Stub stub;

    // ==================== 业务方法（与老 Feign PayClient 一一对应） ====================

    /**
     * 查询支付渠道列表。
     * <p>对应老 Feign：{@code PayClient#listAllPayChannels()}（GET /pay-channels/list）。
     * <p>调用失败时降级返回空列表（而不是 null），调用方可以直接 for/stream 遍历。
     *
     * @return 支付渠道列表；异常时返回空列表
     */
    public List<PayChannelDTO> listAllPayChannels() {
        try {
            var response = stub.listAllPayChannels(com.google.protobuf.Empty.getDefaultInstance());
            return response.getChannelsList().stream()
                    .map(this::toBizPayChannel)
                    .toList();
        } catch (StatusException | StatusRuntimeException e) {
            log.error("调用支付服务异常：listAllPayChannels", e);
            return Collections.emptyList();
        }
    }

    /**
     * 申请支付单，返回支付链接（前端据此生成二维码）。
     * <p>对应老 Feign：{@code PayClient#applyPayOrder(PayApplyDTO)}（POST /pay-orders）。
     * <p>调用失败、或服务端返回空链接时降级返回 null：
     * proto3 的 string 没有 presence，无法区分"服务端没返回"和"返回了空串"，
     * 而支付链接为空对调用方没有任何意义，因此统一归一成 null。
     *
     * @param payApplyDTO 申请支付单的参数信息
     * @return 支付链接；失败时返回 null
     */
    public String applyPayOrder(PayApplyDTO payApplyDTO) {
        try {
            var response = stub.applyPayOrder(toProtoPayApply(payApplyDTO));
            String payUrl = response.getPayUrl();
            return payUrl.isEmpty() ? null : payUrl;
        } catch (StatusException | StatusRuntimeException e) {
            log.error("调用支付服务异常：applyPayOrder, bizOrderNo={}",
                    payApplyDTO == null ? null : payApplyDTO.getBizOrderNo(), e);
            return null;
        }
    }

    /**
     * 根据业务端订单id查询支付结果。
     * <p>对应老 Feign：{@code PayClient#queryPayResult(Long)}（GET /pay-orders/{bizOrderId}/status）。
     * <p>调用失败、或服务端返回 status=0（proto3 默认值，表示没有有效支付单/未支付）时
     * 降级返回 null，与老 Feign 语义一致。
     *
     * @param bizOrderId 业务订单id
     * @return 支付结果；异常或无结果时返回 null
     */
    public PayResultDTO queryPayResult(Long bizOrderId) {
        try {
            var request = com.tjxt.payapi.proto.QueryPayResultRequest.newBuilder()
                    .setBizOrderId(bizOrderId == null ? 0L : bizOrderId)
                    .build();
            var protoResponse = stub.queryPayResult(request);
            // status=0 不是合法业务状态（1/2/3），说明服务端没查到支付单
            if (protoResponse.getStatus() == 0) {
                return null;
            }
            return toBizPayResult(protoResponse);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("调用支付服务异常：queryPayResult, bizOrderId={}", bizOrderId, e);
            return null;
        }
    }

    /**
     * 申请退款。
     * <p>对应老 Feign：{@code PayClient#applyRefund(RefundApplyDTO)}（POST /refund-orders）。
     * <p>调用失败、或服务端返回 status=0 时降级返回 null。
     *
     * @param refundApplyDTO 退款参数
     * @return 退款结果；异常或无结果时返回 null
     */
    public RefundResultDTO applyRefund(RefundApplyDTO refundApplyDTO) {
        try {
            var response = stub.applyRefund(toProtoRefundApply(refundApplyDTO));
            if (response.getStatus() == 0) {
                return null;
            }
            return toBizRefundResult(response);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("调用支付服务异常：applyRefund, bizRefundOrderNo={}",
                    refundApplyDTO == null ? null : refundApplyDTO.getBizRefundOrderNo(), e);
            return null;
        }
    }

    /**
     * 查询退款结果。
     * <p>对应老 Feign：{@code PayClient#queryRefundResult(Long)}（GET /refund-orders/{bizRefundOrderId}/status）。
     * <p>调用失败、或服务端返回 status=0 时降级返回 null。
     *
     * @param bizRefundOrderId 要退款的订单id
     * @return 退款结果；异常或无结果时返回 null
     */
    public RefundResultDTO queryRefundResult(Long bizRefundOrderId) {
        try {
            var request = com.tjxt.payapi.proto.QueryRefundResultRequest.newBuilder()
                    .setBizRefundOrderId(bizRefundOrderId == null ? 0L : bizRefundOrderId)
                    .build();
            var protoResponse = stub.queryRefundResult(request);
            if (protoResponse.getStatus() == 0) {
                return null;
            }
            return toBizRefundResult(protoResponse);
        } catch (StatusException | StatusRuntimeException e) {
            log.error("调用支付服务异常：queryRefundResult, bizRefundOrderId={}", bizRefundOrderId, e);
            return null;
        }
    }

    // ==================== 转换方法 ====================
    // 说明：proto 生成的类与 pay-domain 的 DTO 同名（都叫 PayApplyDTO 等），
    // 因此这里 import 业务 DTO、对 proto 类写全限定名——这是本项目的既有约定
    // （见 message-api 的 SyncSmsClient），可读性上"方法签名用短名"更重要。

    /**
     * 业务版 PayApplyDTO → proto 版 PayApplyDTO。
     *
     * <p>null 字段用 proto3 默认值兜底：这些 DTO 可能来自没做校验的内部调用，
     * 如果直接拆箱 null 会抛 NPE，而 NPE 不会被 gRPC 的 StatusException 捕获，
     * 会直接冒到业务层——所以这里显式判空。</p>
     */
    private com.tjxt.payapi.proto.PayApplyDTO toProtoPayApply(PayApplyDTO biz) {
        if (biz == null) {
            return com.tjxt.payapi.proto.PayApplyDTO.getDefaultInstance();
        }
        return com.tjxt.payapi.proto.PayApplyDTO.newBuilder()
                .setBizOrderNo(biz.getBizOrderNo() == null ? 0L : biz.getBizOrderNo())
                .setBizUserId(biz.getBizUserId() == null ? 0L : biz.getBizUserId())
                .setAmount(biz.getAmount() == null ? 0 : biz.getAmount())
                .setPayChannelCode(biz.getPayChannelCode() == null ? "" : biz.getPayChannelCode())
                .setPayType(biz.getPayType() == null ? 0 : biz.getPayType())
                .setOrderInfo(biz.getOrderInfo() == null ? "" : biz.getOrderInfo())
                .build();
    }

    /**
     * 业务版 RefundApplyDTO → proto 版 RefundApplyDTO。
     */
    private com.tjxt.payapi.proto.RefundApplyDTO toProtoRefundApply(RefundApplyDTO biz) {
        if (biz == null) {
            return com.tjxt.payapi.proto.RefundApplyDTO.getDefaultInstance();
        }
        return com.tjxt.payapi.proto.RefundApplyDTO.newBuilder()
                .setBizOrderNo(biz.getBizOrderNo() == null ? 0L : biz.getBizOrderNo())
                .setBizRefundOrderNo(biz.getBizRefundOrderNo() == null ? 0L : biz.getBizRefundOrderNo())
                .setRefundAmount(biz.getRefundAmount() == null ? 0 : biz.getRefundAmount())
                .build();
    }

    /**
     * proto 版 PayChannelDTO → 业务版 PayChannelDTO。
     */
    private PayChannelDTO toBizPayChannel(com.tjxt.payapi.proto.PayChannelDTO proto) {
        if (proto == null) {
            return null;
        }
        var dto = new PayChannelDTO();
        dto.setId(proto.getId());
        dto.setName(proto.getName());
        dto.setChannelCode(proto.getChannelCode());
        dto.setChannelPriority(proto.getChannelPriority());
        dto.setChannelIcon(proto.getChannelIcon());
        dto.setStatus(proto.getStatus());
        return dto;
    }

    /**
     * proto 版 PayResultDTO → 业务版 PayResultDTO。
     *
     * <p>业务 DTO 字段全部 final，只能用 builder 构造。</p>
     */
    private PayResultDTO toBizPayResult(com.tjxt.payapi.proto.PayResultDTO proto) {
        if (proto == null) {
            return null;
        }
        return PayResultDTO.builder()
                .status(proto.getStatus())
                .msg(proto.getMsg())
                .bizOrderId(proto.getBizOrderId())
                .payOrderNo(proto.getPayOrderNo())
                .payChannel(proto.getPayChannel())
                .successTime(toLocalDateTime(proto.hasSuccessTime() ? proto.getSuccessTime() : null))
                .build();
    }

    /**
     * proto 版 RefundResultDTO → 业务版 RefundResultDTO。
     */
    private RefundResultDTO toBizRefundResult(com.tjxt.payapi.proto.RefundResultDTO proto) {
        if (proto == null) {
            return null;
        }
        return RefundResultDTO.builder()
                .status(proto.getStatus())
                .msg(proto.getMsg())
                .bizPayOrderId(proto.getBizPayOrderId())
                .bizRefundOrderId(proto.getBizRefundOrderId())
                .payOrderNo(proto.getPayOrderNo())
                .refundOrderNo(proto.getRefundOrderNo())
                .payChannel(proto.getPayChannel())
                .refundChannel(proto.getRefundChannel())
                .build();
    }

    /**
     * proto 的 Timestamp → 业务 DTO 的 LocalDateTime。
     *
     * <p>为什么用 {@code ofEpochSecond} 而不是引入 {@code com.google.protobuf.util.Timestamps}：
     * 少一个依赖面，避免 helper jar 的运行时缺失。</p>
     *
     * <p><b>时区口径用 {@link ZoneId#systemDefault()}，与项目其它模块保持一致</b>：
     * 本项目其它服务端（course/user/exam 的 GrpcService）产出 Timestamp 时用的就是系统默认时区，
     * 客户端必须用同一个偏移解释 —— 否则消费方会整体偏移 8 小时。这不是假设：
     * tj-trade 会把 {@code queryPayResult} 返回的这个值直接写进 {@code order.pay_time}，
     * 再 {@code plusMonths} 算出课程有效期，偏 8 小时会直接体现在用户看到的订单时间上。</p>
     *
     * @param timestamp proto 时间戳，可为 null（未支付成功）
     * @return 对应的 LocalDateTime；入参为 null 时返回 null
     */
    private static LocalDateTime toLocalDateTime(com.google.protobuf.Timestamp timestamp) {
        if (timestamp == null) {
            return null;
        }
        return LocalDateTime.ofInstant(
                Instant.ofEpochSecond(timestamp.getSeconds(), timestamp.getNanos()),
                ZoneId.systemDefault());
    }
}
