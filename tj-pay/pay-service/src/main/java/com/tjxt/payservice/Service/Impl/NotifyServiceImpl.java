package com.tjxt.payservice.Service.Impl;

import com.tjxt.paydomain.Constants.PayErrorInfo;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Model.Dto.WxNotifyData;
import com.tjxt.payservice.Service.INotifyService;
import com.tjxt.payservice.Service.IPayNotifyVerifier;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Service.IRefundOrderService;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.CommonException;
import com.tjxt.tjcommon.Utils.DateUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;

/**
 * 处理验签后的支付与退款通知，校验金额并更新状态。
 * <p>状态条件更新保证重复通知幂等，仅更新成功的调用投递 MQ；失败交由渠道重试。
 * <p>验签和报文解析由 IPayNotifyVerifier 完成。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotifyServiceImpl implements INotifyService {

    /** 支付宝异步通知的时间格式（{@code notify_time}） */
    private static final DateTimeFormatter ALI_TIME_FORMAT =
            DateTimeFormatter.ofPattern(DateUtils.DEFAULT_DATE_TIME_FORMAT);

    /** 支付宝通知里表示"交易成功"的状态字面量 */
    private static final String ALI_TRADE_SUCCESS = "TRADE_SUCCESS";

    /** 支付单服务：回调幂等与状态扭转 */
    private final IPayOrderService payOrderService;

    /** 退款单服务：退款回调幂等与状态扭转 */
    private final IRefundOrderService refundOrderService;

    /** 消息发送助手（SCSt）：向业务端投递支付成功 / 退款变更事件 */
    private final StreamMqHelper mqHelper;

    /**
     * 验签/解析端口（实现：{@code Service/Impl/PayNotifyVerifier}）。
     * <p>用 {@link ObjectProvider} 注入：万一实现 Bean 缺失（例如被条件装配排除），
     * 服务仍能启动，但<b>回调会被安全地拒绝</b>（故障时拒绝）并打出明确错误，
     * 绝不"跳过验签继续处理"。</p>
     */
    private final ObjectProvider<IPayNotifyVerifier> notifyVerifierProvider;

    @Override
    public void handleWxPayNotify(String body) {
        log.info("收到微信支付通知：{}", body);
        // 1.验签并解析（验签失败会抛异常 → Controller 应答失败 → 渠道重推）
        WxNotifyData data = requireVerifier().parseWxPayNotify(body);
        if (data == null) {
            // 通知类型不是"支付成功"，不做处理（应答仍为成功，避免渠道无意义重推）
            return;
        }
        // 2.支付成功时间兜底：老代码用 data.getLocalDateTime(..., now) 保证非空，
        //    否则会把 pay_success_time 写成 null
        LocalDateTime successTime = data.getSuccessTime() == null ? LocalDateTime.now() : data.getSuccessTime();

        // 3.校验通知数据，主要是业务校验、幂等校验
        PayOrder payOrder = checkNotifyData(data.getPayOrderNo(), data.getAmount(), successTime);
        if (payOrder == null) {
            return;
        }

        // 4.通知业务服务
        boolean sent = mqHelper.send(
                MqConstants.Binding.PAY_SUCCESS_OUT,
                PayResultDTO.builder()
                        // status 必须是 1/2/3：0 是保留值（见类注释第 4 条）
                        .status(PayResultDTO.SUCCESS)
                        .payChannel(payOrder.getPayChannelCode())
                        .payOrderNo(payOrder.getPayOrderNo())
                        .bizOrderId(payOrder.getBizOrderNo())
                        .successTime(successTime)
                        .build());
        if (sent) {
            payOrderService.markNotifyDelivered(payOrder.getId());
        } else {
            payOrderService.markNotifyFailed(payOrder.getId());
        }
    }

    @Override
    public void handleWxPayRefundNotify(String body) {
        log.info("收到微信退款通知：{}", body);
        // 1.验签并解析（微信 V2 的 req_info 需要解密，细节在 IPayNotifyVerifier 实现里）
        WxNotifyData data = requireVerifier().parseWxRefundNotify(body);
        if (data == null) {
            // 通知类型不是关心的退款事件，直接返回
            log.debug("微信退款通知类型异常");
            return;
        }

        // 2.退款单号必填（老代码同样在这里兜底报错）
        Long refundOrderNo = data.getRefundOrderNo();
        if (refundOrderNo == null) {
            log.error("微信通知数据有误，缺少退款单号");
            throw new BadRequestException("微信通知数据有误，缺少退款单号");
        }
        // 退款状态兜底为「结果未知」：绝不能默认成"失败"，那会导致重复退款
        RefundStatus status = data.getRefundStatus() == null ? RefundStatus.UN_KNOWN : data.getRefundStatus();

        // 3.幂等性校验（状态没变化/并发更新失败都返回 null）
        RefundOrder refundOrder = checkRefundData(refundOrderNo, status, null);
        if (refundOrder == null) {
            return;
        }

        // 4.发送MQ通知业务端
        boolean sent = mqHelper.send(
                MqConstants.Binding.REFUND_CHANGE_OUT,
                RefundResultDTO.builder()
                        .status(status == RefundStatus.SUCCESS ? RefundResultDTO.SUCCESS : RefundResultDTO.FAILED)
                        .bizPayOrderId(refundOrder.getBizOrderNo())
                        .bizRefundOrderId(refundOrder.getBizRefundOrderNo())
                        .refundChannel(refundOrder.getRefundChannel())
                        .refundOrderNo(refundOrder.getRefundOrderNo())
                        // 老代码这里回填的是解密报文里的 "msg" 字段，而微信退款通知（V2/V3）
                        // 都没有该字段，实际恒为 null；为不把整段报文塞进"失败原因"造成误展示，
                        // 这里不再回填。若 Third 层能给出渠道提示信息，可扩展 WxNotifyData 后补上。
                        .build()
        );
        if (sent) {
            refundOrderService.markNotifyDelivered(refundOrder.getId());
        } else {
            refundOrderService.markNotifyFailed(refundOrder.getId());
        }
    }

    @Override
    public void handleAliPayNotify(Map<String, String> request) {
        // 注意：老代码这里用了 log.error（复制粘贴残留），属于误导性日志级别，改为 info
        log.info("收到阿里支付通知信息，request = {}", request);
        // 1.判断是否是成功通知（与老代码一致：先过滤状态，再做验签，避免给非成功通知做无谓的验签开销）
        String tradeStatus = request.get("trade_status");
        if (!StringUtils.equals(tradeStatus, ALI_TRADE_SUCCESS)) {
            // 通知结果不是成功，直接结束
            return;
        }
        // 2.验签（失败必须拒绝：否则任何人都能伪造"支付成功"把订单刷成已支付）
        if (!requireVerifier().verifyAliPayNotify(request)) {
            log.error("阿里支付通知回调验签失败，request = {}", request);
            throw new BadRequestException(PayErrorInfo.INVALID_NOTIFY_PARAM);
        }

        // 3.获取用于业务校验的基本信息
        // 3.1.交易单号（支付宝回传的是字符串，非数字说明报文异常 → 交给 checkNotifyData 判非法参数）
        String outTradeNo = request.get("out_trade_no");
        Long tradingOrderNo = StringUtils.isNumeric(outTradeNo) ? Long.valueOf(outTradeNo) : null;
        // 3.2.订单金额：支付宝返回的是"元"，本项目统一用"分"
        String totalAmount = request.get("total_amount");
        Integer amount = StringUtils.isBlank(totalAmount) ? null : yuan2fen(totalAmount);
        // 3.3.订单支付时间（格式非法时兜底为当前时间）
        LocalDateTime successTime = parseAliNotifyTime(request.get("notify_time"));

        // 4.校验通知数据，主要是业务校验、幂等校验
        PayOrder payOrder = checkNotifyData(tradingOrderNo, amount, successTime);
        if (payOrder == null) {
            return;
        }

        // 5.通知业务服务
        boolean sent = mqHelper.send(
                MqConstants.Binding.PAY_SUCCESS_OUT,
                PayResultDTO.builder()
                        // status 必须是 1/2/3：0 是保留值（见类注释第 4 条）
                        .status(PayResultDTO.SUCCESS)
                        .payOrderNo(payOrder.getPayOrderNo())
                        .payChannel(payOrder.getPayChannelCode())
                        .bizOrderId(payOrder.getBizOrderNo())
                        .successTime(successTime)
                        .build()
        );
        if (sent) {
            payOrderService.markNotifyDelivered(payOrder.getId());
        } else {
            payOrderService.markNotifyFailed(payOrder.getId());
        }
    }

    /**
     * 退款回调的业务校验 + 幂等更新。
     *
     * @param refundOrderNo 退款单号
     * @param status        归一化后的退款状态（调用方保证非 null）
     * @param channel       退款渠道，可为 null（当前调用点都传 null，与老代码一致）
     * @return 需要继续投递 MQ 的退款单；状态未变化或并发更新失败时返回 null
     */
    private RefundOrder checkRefundData(Long refundOrderNo, RefundStatus status, String channel) {
        // 1.查询退款单
        RefundOrder refundOrder = refundOrderService.queryByRefundOrderNo(refundOrderNo);
        // 2.判断是否为空（渠道通知了一个本服务不认识的退款单：报文异常，让渠道重推并告警）
        if (refundOrder == null) {
            throw new BadRequestException("通知数据有误，退款单不存在");
        }
        // 3.判断状态是否变更（没变化说明是重复通知）
        if (status.equalsValue(refundOrder.getStatus())) {
            // 订单状态没有变化，属于重复通知
            return null;
        }
        // 4.更新退款单状态（带旧状态条件 = 乐观锁，并发下只有一个能成功）
        //    outbox 接入：原逻辑是 refundOrderService.lambdaUpdate() 直接更新（原样保留在下方注释），
        //    改为调用带 @Transactional 的服务方法，让「退款单状态 + pay.refund.success 事件」
        //    在同一事务里落库；成功/失败/并发语义与原先一致。
        boolean success = refundOrderService.markRefundStatusFromNotify(refundOrder, status, channel);
        // 原逻辑（未走事务，事件与状态可能不一致）：
        // boolean success = refundOrderService.lambdaUpdate()
        //         .set(RefundOrder::getStatus, status.getValue())
        //         .set(StringUtils.isNotBlank(channel), RefundOrder::getRefundChannel, channel)
        //         .eq(RefundOrder::getId, refundOrder.getId())
        //         .eq(RefundOrder::getStatus, refundOrder.getStatus())
        //         .update();
        if (!success) {
            // 并发通知：别人已经改过状态了，本此不投递
            return null;
        }
        return refundOrder;
    }

    /**
     * 支付回调的公共业务校验 + 幂等扭转（微信与支付宝共用）。
     *
     * @param tradingOrderNo 支付单号
     * @param amount         通知金额，单位分
     * @param successTime    支付成功时间
     * @return 需要继续投递 MQ 的支付单；重复通知或单号不存在时返回 null
     */
    private PayOrder checkNotifyData(Long tradingOrderNo, Integer amount, LocalDateTime successTime) {
        // 1.数据非空校验
        if (tradingOrderNo == null || amount == null) {
            throw new BadRequestException(400, PayErrorInfo.INVALID_NOTIFY_PARAM);
        }
        log.info("支付回调通知：payOrderNo = {},  amount = {}", tradingOrderNo, amount);

        // 2.查询交易单，幂等校验
        PayOrder payOrder = payOrderService.queryByPayOrderNo(tradingOrderNo);
        // 2.1.非空校验
        if (payOrder == null) {
            log.error("支付回调通知的支付单{}不存在", tradingOrderNo);
            return null;
        }
        // 2.2.支付单如果是已支付，属于重复通知，直接幂等返回
        if (payOrder.success()) {
            log.error("支付回调通知的支付单{}已经支付，属于重复通知", tradingOrderNo);
            return null;
        }
        // 2.3.支付单已关闭：钱已到账但无法自动入账，记录待人工处理，避免静默 ACK 后无迹可查
        if (payOrder.closed()) {
            log.error("支付回调通知的支付单{}已关闭，金额到账但无法自动入账，记录待人工处理", tradingOrderNo);
            PayOrder pending = new PayOrder();
            pending.setId(payOrder.getId());
            pending.setNotifyStatus(2);
            pending.setResultCode("PAY_ORDER_CLOSED");
            pending.setResultMsg("支付单已关闭，回调已记录待人工处理");
            payOrderService.updateById(pending);
            return null;
        }

        // 3.校验支付金额（金额不符说明报文被篡改或串单，必须人工介入）
        if (!payOrder.getAmount().equals(amount)) {
            // 金额有误
            // 老代码这里的文案是"微信通知的金额有误"，在支付宝分支同样如此（复制粘贴残留），
            // 这里改成与渠道无关的文案，行为不变（仍是业务异常 → 渠道重推 + 告警）
            log.error("支付回调通知的金额有误，支付单号：{}，通知金额：{}， 实际金额：{}",
                    tradingOrderNo, amount, payOrder.getAmount());
            throw new BizIllegalException("支付回调通知的金额有误");
        }

        // 4.更新订单状态，同时基于乐观锁做幂等处理
        boolean success = payOrderService.markPayOrderSuccess(payOrder.getId(), successTime);
        if (!success) {
            // 如果更新失败，说明是重复通知
            return null;
        }

        return payOrder;
    }

    /**
     * 取验签端口；未装配时 故障时拒绝（拒绝处理），绝不"跳过验签继续放款"。
     */
    private IPayNotifyVerifier requireVerifier() {
        IPayNotifyVerifier verifier = notifyVerifierProvider.getIfAvailable();
        if (verifier == null) {
            log.error("未装配 IPayNotifyVerifier 实现（应为 Service/Impl/PayNotifyVerifier），为保证资金安全拒绝处理回调");
            throw new CommonException("支付回调验签器未装配，拒绝处理回调");
        }
        return verifier;
    }

    /**
     * 元 → 分。
     * <p>等价于老代码的 {@code AliPayService.transferStringAmount2Int}
     * （{@code new BigDecimal(s).multiply(100).intValue()}），但不再依赖 Third 层的静态方法：
     * 那是渠道实现的内部工具，业务层直接调用会把"金额单位约定"耦合到某个渠道类上。</p>
     *
     * @param amount 元字符串，例如 "0.01"
     * @return 分；解析失败抛 {@link BadRequestException}（通知报文异常，让渠道重推）
     */
    private Integer yuan2fen(String amount) {
        try {
            return new BigDecimal(amount.trim()).movePointRight(2).intValue();
        } catch (NumberFormatException e) {
            log.error("支付通知的金额无法解析：{}", amount, e);
            throw new BadRequestException(400, PayErrorInfo.INVALID_NOTIFY_PARAM);
        }
    }

    /**
     * 解析支付宝通知时间（格式 {@code yyyy-MM-dd HH:mm:ss}）。
     *
     * <p>老代码用 {@code DateUtils.parse(...)}，格式非法会直接抛异常导致回调 500；
     * 这里兜底为当前时间并告警：{@code notify_time} 只用于填 {@code pay_success_time}，
     * 不参与任何幂等或金额判定，因它让整笔支付卡住不划算。</p>
     */
    private LocalDateTime parseAliNotifyTime(String notifyTime) {
        if (StringUtils.isBlank(notifyTime)) {
            return LocalDateTime.now();
        }
        try {
            return LocalDateTime.parse(notifyTime, ALI_TIME_FORMAT);
        } catch (DateTimeParseException e) {
            log.warn("支付宝通知时间格式非法，已兜底为当前时间：{}", notifyTime);
            return LocalDateTime.now();
        }
    }
}
