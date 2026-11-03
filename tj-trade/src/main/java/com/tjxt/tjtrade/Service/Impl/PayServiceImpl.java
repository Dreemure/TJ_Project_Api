package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.TypeReference;
import com.tjxt.payapi.Client.PayGrpcClient;
import com.tjxt.paydomain.Constants.PayType;
import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.paydomain.Model.Dto.PayChannelDTO;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Enums.OrderCancelReason;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Model.Dto.OrderDelayQueryDTO;
import com.tjxt.tjtrade.Model.Dto.PayApplyFormDTO;
import com.tjxt.tjtrade.Model.Vo.PayChannelVO;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import com.tjxt.tjtrade.Service.IOrderService;
import com.tjxt.tjtrade.Service.IPayService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;

import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_ALREADY_FINISH;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_NOT_EXISTS;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_OVER_TIME;

/**
 * 支付相关服务实现。
 *
 * <p>移植自老项目 {@code com.tianji.trade.service.impl.PayServiceImpl}。三处关键替换：</p>
 * <ol>
 *     <li>{@code PayClient}（Feign）→ {@link PayGrpcClient}（pay-api 的同步 gRPC 客户端，
 *         Bean 由 {@code PayClientConfiguration} 自动装配，通道名 {@code pay-service}）；</li>
 *     <li>延迟消息：老的 {@code mqHelper.sendDelayMessage(exchange, key, payload, duration)} →
 *         新 {@code StreamMqHelper.sendDelayMessage(绑定名, payload, duration)}，
 *         绑定名 {@code orderDelay-out-0}（→ {@code trade.delay.topic} / {@code delay.order.query}，
 *         {@code delayed-exchange: true}）；</li>
 *     <li>{@code PayType} / 支付 DTO 全部改用 pay-domain 的类型（{@code PayApplyDTO} 只有
 *         {@code @Builder}，必须用 builder 构造）。</li>
 * </ol>
 *
 * <p><b>降级策略（业务侧选择）</b>：{@link PayGrpcClient} 自身已经收敛了异常，
 * 调用失败返回 {@code null}/空集合——所以 <b>null 是正常路径，不是异常</b>：</p>
 * <ul>
 *     <li>渠道列表：返回空列表（页面照常渲染，只是没有渠道可选）；</li>
 *     <li>发起支付：拿不到支付链接 → 抛"支付服务暂不可用，请稍后重试"（下单不能假装成功）；</li>
 *     <li>查询支付结果：拿不到结果<b>不判定为未支付、更不取消订单</b>，有剩余档位就重投，用尽则告警留单人工核对。</li>
 * </ul>
 *
 * <p><b>状态值约定</b>：{@code PayResultDTO.status} 合法值只有 1(支付中)/2(失败)/3(成功)，
 * <b>0 是保留值</b>（proto3 无 presence，客户端把 0 归一成 null），业务判断一律按 1/2/3 写。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayServiceImpl implements IPayService {

    private static final Duration PAY_CHANNEL_TTL = Duration.ofMinutes(5);

    /**
     * 支付服务 gRPC 客户端。
     * <p>Bean 由 pay-api 的 {@code PayClientConfiguration} 自动装配提供，一定存在，
     * 因此直接构造器注入。客户端内部已降级（失败返回 null/空集合），调用点仍需判空。</p>
     */
    private final PayGrpcClient payClient;
    private final IOrderService orderService;
    private final IOrderDetailService detailService;
    private final TradeProperties tradeProperties;
    private final StreamMqHelper mqHelper;

    private final RedisCacheHelper cacheHelper;

    @Override
    public List<PayChannelVO> queryPayChannels() {
        return cacheHelper.getOrLoad(
                "trade:pay-channels",
                new TypeReference<List<PayChannelVO>>() {
                },
                PAY_CHANNEL_TTL,
                Duration.ZERO,
                this::loadPayChannels);
    }

    private List<PayChannelVO> loadPayChannels() {
        List<PayChannelDTO> list = payClient.listAllPayChannels();
        if (CollUtils.isEmpty(list)) {
            // 支付服务不可用时客户端返回空集合，页面降级为空列表
            log.warn("支付渠道列表为空（支付服务不可用或未配置渠道）");
            return CollUtils.emptyList();
        }
        return list.stream()
                // status 可能为 null，用 equals 而不是 ==
                .filter(p -> Integer.valueOf(1).equals(p.getStatus()))
                .map(p -> BeanUtils.copyBean(p, PayChannelVO.class))
                .collect(Collectors.toList());
    }

    @Override
    public String applyPayOrder(PayApplyFormDTO payApply) {
        Long orderId = payApply.getOrderId();
        // 0.入参兜底：orderId 为空时不能直接丢给 MyBatis-Plus 的 getById
        if (orderId == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        // 1.查询订单信息
        Order order = orderService.getById(orderId);
        if (order == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        // 2.判断订单状态
        if (!OrderStatus.NO_PAY.equalsValue(order.getStatus())) {
            // 订单已经支付或关闭
            throw new BizIllegalException(ORDER_ALREADY_FINISH);
        }
        // 3.判断订单是否已经超时
        if (order.getCreateTime() != null
                && order.getCreateTime().plusMinutes(tradeProperties.getPayOrderTTLMinutes()).isBefore(LocalDateTime.now())) {
            // 订单已经超时，无法支付
            throw new BizIllegalException(ORDER_OVER_TIME);
        }
        // 4.查询订单详情
        List<OrderDetail> details = detailService.queryByOrderId(orderId);
        AssertUtils.isNotEmpty(details, ORDER_NOT_EXISTS);

        // 5.封装下单参数并调用支付服务（PayApplyDTO 只有 @Builder，没有无参构造）
        PayApplyDTO payApplyDTO = PayApplyDTO.builder()
                .bizOrderNo(orderId)
                .amount(order.getRealAmount())
                .orderInfo(details.get(0).getName())
                .bizUserId(order.getUserId())
                .payType(PayType.NATIVE.getValue())
                .payChannelCode(payApply.getPayChannelCode())
                .build();
        String url = payClient.applyPayOrder(payApplyDTO);
        // 客户端失败降级返回 null：此时没有支付单可查，直接失败（不投递延迟查询任务）
        if (url == null) {
            log.error("申请支付单失败（支付服务不可用或渠道未返回链接），orderId={}", orderId);
            throw new BizIllegalException("支付服务暂不可用，请稍后重试");
        }
        // 6.通过延迟队列，异步查询支付结果
        sendDelayQueryMessage(OrderDelayQueryDTO.init(orderId));
        return url;
    }

    /**
     * 投递下一个延迟查询消息。
     * <p>用 {@code sendDelayMessage}（消息头 {@code x-delay}）而不是普通 send，
     * 因为 {@code orderDelay-out-0} 绑的是延迟交换机 {@code trade.delay.topic}。</p>
     */
    private void sendDelayQueryMessage(OrderDelayQueryDTO message) {
        mqHelper.sendDelayMessage(
                MqConstants.Binding.ORDER_DELAY_OUT,
                message,
                Duration.ofMillis(message.removeFirst()));
    }

    @Override
    public void queryPayResult(OrderDelayQueryDTO message) {
        // 0.消息体判空
        if (message == null || message.getOrderId() == null) {
            log.error("收到非法的订单延迟查询消息，忽略：{}", message);
            return;
        }
        // 1.获取订单信息
        Long orderId = message.getOrderId();
        Order order = orderService.getById(orderId);
        if (order == null) {
            log.error("要查询状态的订单：{}不存在", orderId);
            return;
        }
        // 2.判断订单状态
        if (!OrderStatus.NO_PAY.equalsValue(order.getStatus())) {
            // 订单已经支付或关闭，任务结束
            return;
        }
        // 3.查询支付状态（客户端降级返回 null 表示"没有有效结果"）
        PayResultDTO payResult = payClient.queryPayResult(orderId);
        if (payResult == null) {
            // 支付服务不可用/查询失败：不能据此判定"未支付"，更不能取消订单
            if (hasMoreDelay(message)) {
                sendDelayQueryMessage(message);
                return;
            }
            log.error("支付结果查询失败且延迟档位已用尽，保留订单待人工核对，orderId={}", orderId);
            return;
        }
        // status 合法值只有 1(支付中)/2(失败)/3(成功)，0 已被客户端归一成 null 走上面的分支
        if (PayResultDTO.SUCCESS != payResult.getStatus()) {
            // 3.1.支付中或支付失败，需要重试查询
            if (!hasMoreDelay(message)) {
                // 重试次数用尽，如果依然未支付，则取消订单
                orderService.cancelOrder(orderId, OrderCancelReason.TIME_OUT);
                return;
            }
            // 发送延迟查询消息，再次查询支付状态
            // ⚠️ 与老项目的一处有意差异（bug 修复）：老代码这里没有 return，
            // 重投之后会继续往下走 handlePaySuccess，把"支付中"的订单直接置为已支付。
            sendDelayQueryMessage(message);
            return;
        }
        // 3.2.支付成功
        orderService.handlePaySuccess(payResult);
    }

    /** 延迟档位是否还有剩余 */
    private boolean hasMoreDelay(OrderDelayQueryDTO message) {
        return CollUtils.isNotEmpty(message.getDelayMillis());
    }
}
