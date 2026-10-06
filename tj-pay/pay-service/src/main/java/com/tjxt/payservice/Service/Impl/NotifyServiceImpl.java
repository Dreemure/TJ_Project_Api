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
 * 第三方支付/退款回调的处理实现。
 *
 * <p>迁移自老项目 {@code com.tianji.pay.service.impl.NotifyServiceImpl}，
 * <b>业务校验、幂等、状态机与 MQ 投递时机 1:1 保留</b>：</p>
 * <ol>
 *   <li>支付宝先判 {@code trade_status=TRADE_SUCCESS} 再验签（与老代码顺序一致）；</li>
 *   <li>微信先验签再看事件类型；</li>
 *   <li>金额与支付单金额必须一致，否则抛业务异常（让渠道重推，人工介入）；</li>
 *   <li>幂等：支付单已成功/已关闭直接返回；最终靠 {@code markPayOrderSuccess} 的
 *       <b>状态条件更新</b>（乐观锁）保证"重复通知只处理一次"；退款单同理，
 *       用 {@code eq(status, 旧状态)} 做条件更新；</li>
 *   <li>只有真正完成状态扭转的那一次通知才发 MQ。</li>
 * </ol>
 *
 * <h3>相对老代码的结构性变化（有意为之）</h3>
 * <ul>
 *   <li><b>不再依赖第三方 SDK</b>：老代码在这里直接用
 *       {@code wechatpay-apache-httpclient}（{@code CertificatesManager}/
 *       {@code NotificationHandler}）与 {@code alipay-easysdk}（{@code Factory}）做验签解密，
 *       而本项目这两个 SDK 都不在 pay-service 依赖里（第三方层已改用 IJPay、微信走 V2）。
 *       因此验签/解密被抽到端口 {@link IPayNotifyVerifier}，实现是
 *       {@code Service/Impl/PayNotifyVerifier}（IJPay 2.8.4 + 微信 V2），
 *       本类只消费归一化后的 {@link WxNotifyData}。</li>
 *   <li><b>入参不含 Web/SDK 类型</b>：方法入参是 {@code String}/{@code Map}，
 *       由 Controller 负责"读请求体/表单"，Service 层不出现 servlet 或渠道 SDK 类型。</li>
 * </ul>
 *
 * <h3>老代码里的真 bug（已修，均在此注明）</h3>
 * <ol>
 *   <li><b>{@code @Lock(PAY_NOTIFY)} 从未生效</b>：老代码把它注在 <b>private 且被
 *       this 自调用</b>的 {@code checkNotifyData} 上，Spring AOP（切面用的是
 *       {@code @Around("@annotation(...)")}）既代理不了 private 方法、也拦不住自调用。
 *       这里<b>不迁移这个无效注解</b>：它要防的"重复通知并发处理"已经由
 *       {@code markPayOrderSuccess} 的乐观锁（{@code in(status, 0, 1)}）与
 *       {@code checkRefundData} 的条件更新兜住，语义与老代码的实际行为一致；
 *       若迁成一把全局锁反而会把所有回调串行化。</li>
 *   <li>金额校验失败时老代码在<b>支付宝分支</b>也抛"微信通知的金额有误"（复制粘贴残留），
 *       这里改成与渠道无关的文案。</li>
 *   <li>支付宝时间解析改用显式 {@code DateTimeFormatter} 并在格式非法时兜底为当前时间
 *       （老代码依赖 {@code DateUtils.parse}，格式非法会直接抛异常）。</li>
 *   <li>MQ 消息体补 {@code status=SUCCESS}：0 是 DTO/proto 层的保留值（"无有效结果"），
 *       而这条消息的语义就是"支付成功"。</li>
 * </ol>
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
     * 服务仍能启动，但<b>回调会被安全地拒绝</b>（fail-closed）并打出明确错误，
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
        mqHelper.send(
                MqConstants.Binding.PAY_SUCCESS_OUT,
                PayResultDTO.builder()
                        // status 必须是 1/2/3：0 是保留值（见类注释第 4 条）
                        .status(PayResultDTO.SUCCESS)
                        .payChannel(payOrder.getPayChannelCode())
                        .payOrderNo(payOrder.getPayOrderNo())
                        .bizOrderId(payOrder.getBizOrderNo())
                        .successTime(successTime)
                        .build());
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
        mqHelper.send(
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
        mqHelper.send(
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
        boolean success = refundOrderService.lambdaUpdate()
                .set(RefundOrder::getStatus, status.getValue())
                .set(StringUtils.isNotBlank(channel), RefundOrder::getRefundChannel, channel)
                .eq(RefundOrder::getId, refundOrder.getId())
                .eq(RefundOrder::getStatus, refundOrder.getStatus())
                .update();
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
        // 2.2.支付单如果是已支付或已关闭，则不能重复处理
        if (payOrder.success() || payOrder.closed()) {
            log.error("支付回调通知的支付单{}已经支付或已经关闭，属于重复通知", tradingOrderNo);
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
     * 取验签端口；未装配时 fail-closed（拒绝处理），绝不"跳过验签继续放款"。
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
