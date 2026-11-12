package com.tjxt.payservice.Service.Impl;

import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.paydomain.Constants.PayConstants;
import com.tjxt.paydomain.Constants.PayErrorInfo;
import com.tjxt.paydomain.Constants.PayType;
import com.tjxt.paydomain.Model.Dto.PayApplyDTO;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Enums.NotifyStatus;
import com.tjxt.payservice.Mapper.PayOrderMapper;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Third.IPayService;
import com.tjxt.payservice.Third.Model.PayStatus;
import com.tjxt.payservice.Third.Model.PayStatusResponse;
import com.tjxt.payservice.Third.Model.PrepayResponse;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Redisson.Annotations.Lock;
import com.tjxt.tjcommon.Autoconfigure.Redisson.Enums.LockStrategy;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import jakarta.annotation.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;

import static com.tjxt.paydomain.Constants.PayErrorInfo.PAY_ORDER_ALREADY_CLOSE;
import static com.tjxt.paydomain.Constants.PayErrorInfo.PAY_ORDER_ALREADY_CLOSE_CODE;
import static com.tjxt.paydomain.Constants.PayErrorInfo.PAY_ORDER_ALREADY_PAY;
import static com.tjxt.paydomain.Constants.PayErrorInfo.PAY_ORDER_ALREADY_PAY_CODE;
import static com.tjxt.paydomain.Constants.PayErrorInfo.PAY_ORDER_NOT_FOUND;

/**
 * 管理支付单申请、查询与关闭，按业务单号检查幂等。
 * <p>先落单再调用渠道，保留失败记录供对账补偿；状态变更使用条件更新。
 * <p>支付类型校验放在业务入口，HTTP 与 gRPC 调用均须执行。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PayOrderServiceImpl extends ServiceImpl<PayOrderMapper, PayOrder> implements IPayOrderService {

    /**
     * 渠道实现集合：Bean 名 = 渠道编码（{@code Third/AliPayService}、{@code Third/WxPayService}
     * 都通过 {@code @Service(渠道码)} 注册），因此这里按 {@code payChannelCode} 直接取用，
     * 新增渠道不需要改本类。
     */
    @Resource
    private Map<String, IPayService> payServiceChannels;

    /** 消息发送助手（SCSt），发送「支付成功」事件给业务端（tj-trade） */
    private final StreamMqHelper mqHelper;

    @Override
    @Lock(name = PayConstants.RedisKeyFormatter.PAY_APPLY, leaseTime = 3, autoUnlock = false)
    public String applyPayOrder(PayApplyDTO payApplyDTO) {
        log.debug("准备创建支付单，业务订单号：{}", payApplyDTO.getBizOrderNo());
        // 0.支付方式校验：本项目只支持扫码支付（NATIVE）。
        //    ⚠ 老代码把这段校验写在 Controller 里，因为当时只有 Feign/HTTP 一个入口；
        //      本次迁移新增了 gRPC 入口（Grpc/PayGrpcService），它直接调本方法、不经过 Controller，
        //      校验留在 Controller 就会被绕过（非扫码请求会一路建单到渠道调用才失败）。
        //      因此下沉到服务层，两个入口共享同一道闸；对 HTTP 入口而言异常类型与文案都没变，
        //      行为与老代码一致。
        if (!PayType.NATIVE.equalsValue(payApplyDTO.getPayType())) {
            throw new BadRequestException(PayErrorInfo.INVALID_PAY_TYPE);
        }
        // 1.选择支付渠道
        IPayService payService = payServiceChannels.get(payApplyDTO.getPayChannelCode());
        if (payService == null) {
            log.error("用户选择的支付渠道不存在，业务单号：{}", payApplyDTO.getBizOrderNo());
            throw new BadRequestException(PayErrorInfo.INVALID_PAY_CHANNEL);
        }

        // 2.幂等性校验（内部可能新建支付单）
        PayOrder payOrder = checkIdempotent(payApplyDTO);
        if (StringUtils.isNotBlank(payOrder.getQrCodeUrl())) {
            log.debug("支付链接已经存在，不再重新创建，直接返回");
            return payOrder.getQrCodeUrl();
        }

        // 3.需要生成新支付链接，调用第三方，完成支付单下单
        PrepayResponse prepayResponse = payService.createPrepayOrder(
                payApplyDTO.getOrderInfo(), payOrder.getPayOrderNo().toString(), payOrder.getAmount());

        // 4.更新支付链接等信息到数据库（无论成功失败都要落结果码，便于排障）
        updatePayResult2DB(prepayResponse, payOrder.getId());

        if (!prepayResponse.isSuccess()) {
            log.error("预创建支付单失败，详情：{}", prepayResponse.getDetail());
            throw new BizIllegalException(PayErrorInfo.CREATE_PAY_ORDER_FAILED);
        }
        // 5.返回支付链接
        log.debug("支付单生成成功，返回支付链接：{}", prepayResponse.getPayUrl());
        return prepayResponse.getPayUrl();
    }

    /**
     * 申请微信小程序 JSAPI 支付，必须提供 openid。
     * <p>返回预支付单和客户端二次签名参数，不能复用扫码支付的链接结果。
     */
    @Override
    @Lock(name = PayConstants.RedisKeyFormatter.PAY_APPLY, leaseTime = 3, autoUnlock = false)
    public PrepayResponse applyMiniAppPayOrder(PayApplyDTO payApplyDTO, String openId) {
        log.debug("准备创建小程序支付单，业务订单号：{}", payApplyDTO.getBizOrderNo());

        // 0.支付方式校验：小程序支付固定为 MINI_APP(=2)，与扫码支付(NATIVE=4) 互斥。
        //    放在服务层而不是 Controller，理由与 applyPayOrder 相同（gRPC/其它入口也会经过这里）。
        if (!PayType.MINI_APP.equalsValue(payApplyDTO.getPayType())) {
            throw new BadRequestException(PayErrorInfo.INVALID_PAY_TYPE);
        }

        // 1.选择支付渠道
        IPayService payService = payServiceChannels.get(payApplyDTO.getPayChannelCode());
        if (payService == null) {
            log.error("用户选择的支付渠道不存在，业务单号：{}", payApplyDTO.getBizOrderNo());
            throw new BadRequestException(PayErrorInfo.INVALID_PAY_CHANNEL);
        }

        // 2.幂等性校验（内部可能新建支付单）。支付成功/已关闭的旧单会在这里直接抛异常
        PayOrder payOrder = checkIdempotent(payApplyDTO);

        // 3.调渠道下单 + 二次签名，拿到小程序端调起支付所需的参数
        PrepayResponse prepayResponse = payService.createMiniAppPrepayOrder(
                payApplyDTO.getOrderInfo(), payOrder.getPayOrderNo().toString(),
                payOrder.getAmount(), openId);

        // 4.落库（无论成功失败都写结果码，便于排障）
        updateMiniAppPayResult2DB(prepayResponse, payOrder.getId());

        if (!prepayResponse.isSuccess()) {
            log.error("小程序预创建支付单失败，详情：{}", prepayResponse.getDetail());
            throw new BizIllegalException(PayErrorInfo.CREATE_PAY_ORDER_FAILED);
        }

        log.debug("小程序支付单生成成功，prepayId={}", prepayResponse.getPrepayId());
        return prepayResponse;
    }

    /**
     * 小程序下单结果的落库。
     *
     * <p>与 {@link #updatePayResult2DB} 的差异：**不写 `qr_code_url`** ——
     * 小程序支付没有二维码，写进去会让对账逻辑误以为"链接已生成"而跳过重新下单。
     * 同样保留"落库失败不影响下单返回"的有意设计（异常只记日志）。</p>
     */
    private void updateMiniAppPayResult2DB(PrepayResponse prepayResponse, Long payOrderId) {
        try {
            lambdaUpdate()
                    .set(prepayResponse.isSuccess(), PayOrder::getStatus, PayStatus.WAIT_BUYER_PAY.getValue())
                    .set(!prepayResponse.isSuccess(), PayOrder::getResultCode, prepayResponse.getCode())
                    .set(!prepayResponse.isSuccess(), PayOrder::getResultMsg, prepayResponse.getMsg())
                    .eq(PayOrder::getId, payOrderId)
                    .update();
        } catch (Exception e) {
            log.error("更新小程序支付单结果到数据时发生异常", e);
        }
    }

    /**
     * 把渠道下单结果写回支付单。
     * <p>成功：写二维码链接 + 状态置「待支付」；失败：只写结果码/结果信息（状态保持「待提交」）。
     * 老代码在这里 try/catch 吞掉异常：这是"结果落库失败不能影响下单返回"的有意设计，
     * 保留原样（异常会被日志记录）。</p>
     */
    private void updatePayResult2DB(PrepayResponse prepayResponse, Long payOrderId) {
        try {
            lambdaUpdate()
                    .set(prepayResponse.isSuccess(), PayOrder::getQrCodeUrl, prepayResponse.getPayUrl())
                    .set(prepayResponse.isSuccess(), PayOrder::getStatus, PayStatus.WAIT_BUYER_PAY.getValue())
                    .set(!prepayResponse.isSuccess(), PayOrder::getResultCode, prepayResponse.getCode())
                    .set(!prepayResponse.isSuccess(), PayOrder::getResultMsg, prepayResponse.getMsg())
                    .eq(PayOrder::getId, payOrderId)
                    .update();
        } catch (Exception e) {
            log.error("更新支付单结果到数据时发生异常", e);
        }
    }

    /**
     * 由支付申请参数构造支付单初始态。
     */
    private PayOrder buildPayOrder(PayApplyDTO payApplyDTO) {
        // 1.数据转换（业务字段：bizOrderNo/bizUserId/amount/payType/payChannelCode/notifyUrl 等）
        PayOrder payOrder = BeanUtils.toBean(payApplyDTO, PayOrder.class);
        // 2.初始化状态机与回调相关字段
        payOrder.setNotifyTimes(0);
        payOrder.setNotifyStatus(NotifyStatus.UN_CALL.getValue());
        // 支付有效期 120 分钟：与老项目一致，超时后由对账任务关单
        payOrder.setPayOverTime(LocalDateTime.now().plusMinutes(120L));
        payOrder.setStatus(PayStatus.NOT_COMMIT.getValue());
        return payOrder;
    }

    /**
     * 幂等性校验：同一业务订单号只允许有一条支付单。
     *
     * @return 可继续使用的支付单（已存在且未支付的旧单，或新建的单）
     */
    private PayOrder checkIdempotent(PayApplyDTO payApplyDTO) {
        // 1.首先查询支付订单
        PayOrder oldOrder = queryByBizOrderNo(payApplyDTO.getBizOrderNo());
        // 2.判断是否存在
        if (oldOrder == null) {
            // 不存在支付单，说明是第一次，写入新的支付单并返回
            PayOrder payOrder = buildPayOrder(payApplyDTO);
            // 支付单号用雪花算法生成：既是主键之外的第二唯一键，也是提交给第三方的商户订单号
            payOrder.setPayOrderNo(IdWorker.getId());
            save(payOrder);
            return payOrder;
        }
        // 3.旧单已经存在，判断是否支付成功
        if (PayStatus.TRADE_SUCCESS.equalsValue(oldOrder.getStatus())) {
            // 已经支付成功，抛出异常（终态，不可重开）
            throw new BizIllegalException(PAY_ORDER_ALREADY_PAY_CODE, PAY_ORDER_ALREADY_PAY);
        }
        // 4.旧单已经存在，判断是否已经关闭
        if (PayStatus.TRADE_CLOSED.equalsValue(oldOrder.getStatus())) {
            // 已经关闭，抛出异常（终态）
            throw new BizIllegalException(PAY_ORDER_ALREADY_CLOSE_CODE, PAY_ORDER_ALREADY_CLOSE);
        }
        // 5.旧单已经存在，判断支付渠道是否一致
        if (!StringUtils.equals(oldOrder.getPayChannelCode(), payApplyDTO.getPayChannelCode())) {
            // 支付渠道不一致，需要重置数据，然后重新申请支付单（复用原 id 与原 payOrderNo，
            // 因为 payOrderNo 已被旧渠道占位，换渠道只是重新下单，不改单号）
            PayOrder payOrder = buildPayOrder(payApplyDTO);
            payOrder.setId(oldOrder.getId());
            payOrder.setQrCodeUrl("");
            updateById(payOrder);
            payOrder.setPayOrderNo(oldOrder.getPayOrderNo());
            return payOrder;
        }
        // 6.旧单已经存在，且可能是未支付或未提交，且支付渠道一致，直接返回旧数据
        return oldOrder;
    }

    @Override
    public PayOrder queryByBizOrderNo(Long bizOrderNo) {
        return lambdaQuery()
                .eq(PayOrder::getBizOrderNo, bizOrderNo)
                .one();
    }

    @Override
    public PayResultDTO queryPayResult(Long bizOrderNo) {
        // 1.查询支付单
        PayOrder payOrder = queryByBizOrderNo(bizOrderNo);
        if (payOrder == null) {
            throw new BizIllegalException(PAY_ORDER_NOT_FOUND);
        }
        // 2.判断支付状态
        if (payOrder.success()) {
            // 2.1.支付成功
            // ⚠ 老代码这里漏了 .status(...)，返回的 status 是 0；而 0 在 proto/gRPC 契约里是
            //    保留值（客户端据此判定"无有效结果"并降级为 null），会让"查询已支付订单"永远拿不到结果。
            //    这里补成 SUCCESS(3)，其余字段与老代码一致。
            return PayResultDTO.builder()
                    .status(PayResultDTO.SUCCESS)
                    .payOrderNo(payOrder.getPayOrderNo())
                    .successTime(payOrder.getPaySuccessTime())
                    .payChannel(payOrder.getPayChannelCode())
                    .build();
        }
        // 2.2.未支付（待提交/待支付）：统一回报「支付中」
        if (payOrder.notCommit() || payOrder.waitBuyerPay()) {
            return PayResultDTO.builder()
                    .status(PayStatus.WAIT_BUYER_PAY.getValue())
                    .build();
        }
        // 2.3.支付失败/已关闭
        return PayResultDTO.builder()
                .status(PayStatus.TRADE_CLOSED.getValue())
                .msg(payOrder.getResultMsg())
                .build();
    }

    @Override
    public PayOrder queryByPayOrderNo(Long payOrderNo) {
        return lambdaQuery().eq(PayOrder::getPayOrderNo, payOrderNo).one();
    }

    @Override
    public boolean markPayOrderSuccess(Long id, LocalDateTime successTime) {
        // 状态机 + 乐观锁：只有「待提交/待支付」才能改成「支付成功」，
        // 因此重复回调时 update 影响 0 行，返回 false，天然幂等。
        return lambdaUpdate()
                .set(PayOrder::getStatus, PayStatus.TRADE_SUCCESS.getValue())
                // 置为「回调进行中」：表示还需要通知业务端（后续由业务端确认后改 SUCCESS）
                .set(PayOrder::getNotifyStatus, NotifyStatus.CALLING.getValue())
                .set(PayOrder::getPaySuccessTime, successTime)
                .eq(PayOrder::getId, id)
                // 支付状态的乐观锁判断
                .in(PayOrder::getStatus, PayStatus.NOT_COMMIT.getValue(), PayStatus.WAIT_BUYER_PAY.getValue())
                .update();
    }

    @Override
    public PageDTO<PayOrder> queryPayingOrderByPage(int pageNo, int size) {
        // 1.分页和排序条件
        Page<PayOrder> page = new Page<>(pageNo, size);
        // MyBatis-Plus 3.5.17 已移除 new OrderItem(column, asc) 构造器，改用静态工厂
        page.addOrder(OrderItem.asc("id"));
        // 2.查询（只查「待支付」，待提交的单子还没提交给渠道，不需要对账）
        Page<PayOrder> result = lambdaQuery()
                .eq(PayOrder::getStatus, PayStatus.WAIT_BUYER_PAY.getValue())
                .page(page);
        return PageDTO.of(result);
    }

    @Override
    public PageDTO<PayOrder> queryNotifyPendingByPage(int pageNo, int size) {
        Page<PayOrder> page = new Page<>(pageNo, size);
        page.addOrder(OrderItem.asc("id"));
        Page<PayOrder> result = lambdaQuery()
                .eq(PayOrder::getStatus, PayStatus.TRADE_SUCCESS.getValue())
                .in(PayOrder::getNotifyStatus,
                        NotifyStatus.UN_CALL.getValue(), NotifyStatus.CALLING.getValue(), NotifyStatus.FAILED.getValue())
                .lt(PayOrder::getNotifyTimes, 10)
                .page(page);
        return PageDTO.of(result);
    }

    @Override
    public boolean markNotifyDelivered(Long id) {
        return lambdaUpdate()
                .set(PayOrder::getNotifyStatus, NotifyStatus.SUCCESS.getValue())
                .eq(PayOrder::getId, id)
                .ne(PayOrder::getNotifyStatus, NotifyStatus.SUCCESS.getValue())
                .update();
    }

    @Override
    public boolean markNotifyFailed(Long id) {
        return lambdaUpdate()
                .set(PayOrder::getNotifyStatus, NotifyStatus.FAILED.getValue())
                .setSql("notify_times = COALESCE(notify_times, 0) + 1")
                .eq(PayOrder::getId, id)
                .ne(PayOrder::getNotifyStatus, NotifyStatus.SUCCESS.getValue())
                .update();
    }

    @Override
    public void retryNotify(PayOrder payOrder) {
        PayResultDTO message = PayResultDTO.builder()
                .status(PayResultDTO.SUCCESS)
                .payOrderNo(payOrder.getPayOrderNo())
                .bizOrderId(payOrder.getBizOrderNo())
                .payChannel(payOrder.getPayChannelCode())
                .successTime(payOrder.getPaySuccessTime())
                .build();
        if (mqHelper.send(MqConstants.Binding.PAY_SUCCESS_OUT, message)) {
            markNotifyDelivered(payOrder.getId());
        } else {
            markNotifyFailed(payOrder.getId());
        }
    }

    @Override
    @Lock(name = PayConstants.RedisKeyFormatter.PAY_ORDER_CHECK_TASK, lockStrategy = LockStrategy.SKIP_AFTER_RETRY_TIMEOUT)
    public void checkPayOrder(PayOrder payOrder) {
        // 1.选择支付渠道
        IPayService payService = payServiceChannels.get(payOrder.getPayChannelCode());
        if (payService == null) {
            log.error("支付渠道不存在，业务单号：{}", payOrder.getBizOrderNo());
            // 异常订单，需要关闭支付单
            closeOrder(payOrder.getId());
            return;
        }
        // 2.判断订单是否超时
        if (payOrder.getPayOverTime() != null && payOrder.getPayOverTime().isBefore(LocalDateTime.now())) {
            log.debug("支付单{}已经超时，关闭订单", payOrder.getPayOrderNo());
            closeOrder(payOrder.getId());
            return;
        }
        // 3.查询支付状态
        PayStatusResponse response = payService.queryPayOrderStatus(payOrder.getPayOrderNo().toString());
        Integer payStatus = response.getPayStatus();
        // 3.1.判断是否查询失败或者正在支付
        //     （PayStatus.WAIT_BUYER_PAY.equalsValue(null) 为 false，所以这里必须显式判空）
        if (!response.isSuccess() || payStatus == null || PayStatus.WAIT_BUYER_PAY.equalsValue(payStatus)) {
            // 查询异常或正在支付，结束
            return;
        }
        // 3.2.判断支付状态是否变更
        if (payStatus.equals(payOrder.getStatus())) {
            // 支付状态没有变更
            return;
        }
        // 3.3.状态是支付成功或失败，直接更新订单状态
        updatePayStatus2DB(response, payOrder.getId());
        // 3.4.判断状态是否是成功，成功需要发送MQ消息通知业务端
        if (PayStatus.TRADE_SUCCESS.equalsValue(response.getPayStatus())) {
            boolean sent = mqHelper.send(
                    MqConstants.Binding.PAY_SUCCESS_OUT,
                    PayResultDTO.builder()
                            // status 补为 SUCCESS：0 是保留值（见类注释第 4 条）
                            .status(PayResultDTO.SUCCESS)
                            .payOrderNo(payOrder.getPayOrderNo())
                            .bizOrderId(payOrder.getBizOrderNo())
                            .payChannel(payOrder.getPayChannelCode())
                            .successTime(response.getSuccessTime())
                            .build()
            );
            if (sent) {
                markNotifyDelivered(payOrder.getId());
            } else {
                markNotifyFailed(payOrder.getId());
            }
        }
    }

    /**
     * 把渠道查询到的状态写回支付单。
     * <p>与老代码一致：这里的更新<b>不带状态条件</b>（对账场景下渠道状态是权威结果），
     * 失败只记日志不抛出，避免一个坏单子中断整批对账。</p>
     */
    private void updatePayStatus2DB(PayStatusResponse response, Long id) {
        try {
            lambdaUpdate()
                    .set(PayOrder::getStatus, response.getPayStatus())
                    .set(PayStatus.TRADE_SUCCESS.equalsValue(response.getPayStatus()),
                            PayOrder::getNotifyStatus, NotifyStatus.CALLING.getValue())
                    .set(PayOrder::getResultCode, response.getCode() == null ? "" : response.getCode())
                    .set(PayOrder::getResultMsg, response.getMsg() == null ? "" : response.getMsg())
                    .eq(PayOrder::getId, id)
                    .update();
        } catch (Exception e) {
            log.error("更新支付单结果到数据时发生异常", e);
        }
    }

    /**
     * 关闭支付单（超时或渠道不存在）。
     */
    private void closeOrder(Long id) {
        PayOrder payOrder = new PayOrder();
        payOrder.setId(id);
        payOrder.setStatus(PayStatus.TRADE_CLOSED.getValue());
        updateById(payOrder);
    }
}
