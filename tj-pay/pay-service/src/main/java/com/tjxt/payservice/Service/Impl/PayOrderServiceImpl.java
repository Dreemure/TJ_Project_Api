package com.tjxt.payservice.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.conditions.update.LambdaUpdateChainWrapper;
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
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Autoconfigure.Redisson.Annotations.Lock;
import com.tjxt.tjcommon.Autoconfigure.Redisson.Enums.LockStrategy;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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

    /** outbox 事件写入器：支付成功事件与支付单状态在同一事务内落库，由 OutboxRelay 异步投递 */
    private final OutboxWriter outboxWriter;

    /**
     * 事务模板：{@link #updatePayStatus2DB} 是私有方法、由本类自调用，{@code @Transactional}
     * 无法被 Spring 代理拦截；用事务模板把「状态条件更新 + pay.success 事件」包进同一事务，
     * 同时避免把渠道 HTTP 查询卷进长事务。
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * 构造注入：{@code mqHelper}、{@code outboxWriter}、事务管理器均为必需依赖。
     * <p>不用 {@code @RequiredArgsConstructor} 是因为需要由事务管理器预先构建只读的
     * {@link TransactionTemplate}（Boot 4.x 不再自动注册 TransactionTemplate Bean）。</p>
     */
    public PayOrderServiceImpl(StreamMqHelper mqHelper,
                               OutboxWriter outboxWriter,
                               PlatformTransactionManager transactionManager) {
        this.mqHelper = mqHelper;
        this.outboxWriter = outboxWriter;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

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
        savePrepayResult(prepayResponse, payOrder, true);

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
     * @param payApplyDTO 调用方传入的支付申请数据
     * @param openId 开放 ID
     * @return prepay响应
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
        savePrepayResult(prepayResponse, payOrder, false);

        if (!prepayResponse.isSuccess()) {
            log.error("小程序预创建支付单失败，详情：{}", prepayResponse.getDetail());
            throw new BizIllegalException(PayErrorInfo.CREATE_PAY_ORDER_FAILED);
        }

        log.debug("小程序支付单生成成功，prepayId={}", prepayResponse.getPrepayId());
        return prepayResponse;
    }

    /** 保存当前渠道的预支付结果。扫码支付同时记录二维码链接。 */
    private void savePrepayResult(PrepayResponse prepayResponse, PayOrder payOrder, boolean includeQrCode) {
        boolean updated;
        try {
            updated = updateCurrentPayAttempt(payOrder)
                    .set(includeQrCode && prepayResponse.isSuccess(), PayOrder::getQrCodeUrl, prepayResponse.getPayUrl())
                    .set(prepayResponse.isSuccess(), PayOrder::getStatus, PayStatus.WAIT_BUYER_PAY.getValue())
                    .set(!prepayResponse.isSuccess(), PayOrder::getResultCode, prepayResponse.getCode())
                    .set(!prepayResponse.isSuccess(), PayOrder::getResultMsg, prepayResponse.getMsg())
                    .update();
        } catch (Exception e) {
            log.error("更新支付单结果到数据时发生异常", e);
            return;
        }
        if (!updated) {
            var current = queryByBizOrderNo(payOrder.getBizOrderNo());
            ensurePayOrderIsOpen(current);
            if (!StringUtils.equals(current.getPayChannelCode(), payOrder.getPayChannelCode())) {
                throw new BizIllegalException(PayErrorInfo.CREATE_PAY_ORDER_FAILED);
            }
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
        ensurePayOrderIsOpen(oldOrder);
        // 旧单未结束时可复用原 id 和支付单号切换渠道。
        if (!StringUtils.equals(oldOrder.getPayChannelCode(), payApplyDTO.getPayChannelCode())) {
            PayOrder payOrder = buildPayOrder(payApplyDTO);
            payOrder.setId(oldOrder.getId());
            payOrder.setQrCodeUrl("");
            if (!updateCurrentPayAttempt(oldOrder).update(payOrder)) {
                ensurePayOrderIsOpen(queryByBizOrderNo(payApplyDTO.getBizOrderNo()));
                throw new BizIllegalException(PayErrorInfo.CREATE_PAY_ORDER_FAILED);
            }
            payOrder.setPayOrderNo(oldOrder.getPayOrderNo());
            return payOrder;
        }
        return oldOrder;
    }

    private void ensurePayOrderIsOpen(PayOrder payOrder) {
        if (payOrder == null) {
            throw new BizIllegalException(PAY_ORDER_NOT_FOUND);
        }
        if (payOrder.success()) {
            throw new BizIllegalException(PAY_ORDER_ALREADY_PAY_CODE, PAY_ORDER_ALREADY_PAY);
        }
        if (payOrder.closed()) {
            throw new BizIllegalException(PAY_ORDER_ALREADY_CLOSE_CODE, PAY_ORDER_ALREADY_CLOSE);
        }
    }

    private LambdaUpdateChainWrapper<PayOrder> updateOpenPayOrder(Long id) {
        return lambdaUpdate()
                .eq(PayOrder::getId, id)
                .in(PayOrder::getStatus, PayStatus.NOT_COMMIT.getValue(), PayStatus.WAIT_BUYER_PAY.getValue());
    }

    private LambdaUpdateChainWrapper<PayOrder> updateCurrentPayAttempt(PayOrder payOrder) {
        return updateOpenPayOrder(payOrder.getId())
                .eq(PayOrder::getPayChannelCode, payOrder.getPayChannelCode());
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
    @Transactional(rollbackFor = Exception.class)
    public boolean markPayOrderSuccess(Long id, LocalDateTime successTime) {
        // 状态机 + 乐观锁：只有「待提交/待支付」才能改成「支付成功」，
        // 因此重复回调时 update 影响 0 行，返回 false，天然幂等。
        boolean updated = updateOpenPayOrder(id)
                .set(PayOrder::getStatus, PayStatus.TRADE_SUCCESS.getValue())
                // 置为「回调进行中」：表示还需要通知业务端（后续由业务端确认后改 SUCCESS）
                .set(PayOrder::getNotifyStatus, NotifyStatus.CALLING.getValue())
                .set(PayOrder::getPaySuccessTime, successTime)
                .update();
        // ===== outbox 接入：支付成功事件（渠道回调路径） =====
        // 原逻辑未改动，只在 DB 写成功之后追加：append 失败会随 @Transactional 一起回滚，
        // 保证「支付单状态 + pay.success 事件」同生共死；payload 只放非敏感字段。
        if (updated) {
            PayOrder payOrder = getById(id);
            if (payOrder != null) {
                appendPaySuccessEvent(payOrder, successTime);
            }
        }
        return updated;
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
        notifyPaymentSuccess(payOrder, payOrder.getPaySuccessTime());
    }

    private void notifyPaymentSuccess(PayOrder payOrder, LocalDateTime successTime) {
        PayResultDTO message = PayResultDTO.builder()
                .status(PayResultDTO.SUCCESS)
                .payOrderNo(payOrder.getPayOrderNo())
                .bizOrderId(payOrder.getBizOrderNo())
                .payChannel(payOrder.getPayChannelCode())
                .successTime(successTime)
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
            closeOrder(updateCurrentPayAttempt(payOrder));
            return;
        }
        // 2.判断订单是否超时
        LocalDateTime now = LocalDateTime.now();
        if (payOrder.getPayOverTime() != null && payOrder.getPayOverTime().isBefore(now)) {
            log.debug("支付单{}已经超时，关闭订单", payOrder.getPayOrderNo());
            closeOrder(updateCurrentPayAttempt(payOrder).lt(PayOrder::getPayOverTime, now));
            return;
        }
        // 3.查询支付状态
        PayStatusResponse response = payService.queryPayOrderStatus(payOrder.getPayOrderNo().toString());
        Integer payStatus = response.getPayStatus();
        boolean paid = PayStatus.TRADE_SUCCESS.equalsValue(payStatus);
        if (!response.isSuccess() || (!paid && !PayStatus.TRADE_CLOSED.equalsValue(payStatus))) {
            return;
        }
        // 回调和对账都从未结束状态迁移，只有本次更新成功时才发支付成功通知。
        if (updatePayStatus2DB(response, payOrder, paid) && paid) {
            notifyPaymentSuccess(payOrder, response.getSuccessTime());
        }
    }

    private boolean updatePayStatus2DB(PayStatusResponse response, PayOrder payOrder, boolean paid) {
        try {
            // 本方法由 checkPayOrder 私有调用（自调用），@Transactional 不生效；
            // 用事务模板把「条件更新 + pay.success 事件」包进同一事务，
            // 渠道 HTTP 查询已在模板外完成，不会被卷进事务。
            Boolean updated = transactionTemplate.execute(status -> {
                boolean success = updateCurrentPayAttempt(payOrder)
                        .set(PayOrder::getStatus, response.getPayStatus())
                        .set(paid, PayOrder::getNotifyStatus, NotifyStatus.CALLING.getValue())
                        .set(paid, PayOrder::getPaySuccessTime, response.getSuccessTime())
                        .set(PayOrder::getResultCode, response.getCode() == null ? "" : response.getCode())
                        .set(PayOrder::getResultMsg, response.getMsg() == null ? "" : response.getMsg())
                        .update();
                // ===== outbox 接入：支付成功事件（定时对账路径） =====
                // 原逻辑未改动，只在条件更新成功之后追加；append 失败会随事务一起回滚，
                // 支付单保持「待支付/待提交」，由下一轮对账重试，不会出现「状态成功但事件丢失」。
                if (success && paid) {
                    appendPaySuccessEvent(payOrder, response.getSuccessTime());
                }
                return success;
            });
            return Boolean.TRUE.equals(updated);
        } catch (Exception e) {
            log.error("对账结果落库失败，支付单号：{}", payOrder.getPayOrderNo(), e);
            return false;
        }
    }

    /**
     * 追加「支付成功」outbox 事件。
     * <p>payload 只放非敏感字段：业务订单号、金额（分）、支付用户 id、支付单号、渠道、成功时间；
     * 不含姓名、手机号、证件号等个人信息。聚合 id 用支付单主键，业务单号放在 payload 里，
     * 与 tj-user/tj-trade 的接入约定保持一致。</p>
     */
    private void appendPaySuccessEvent(PayOrder payOrder, LocalDateTime successTime) {
        Map<String, Object> payload = Map.of(
                "bizOrderNo", payOrder.getBizOrderNo() == null ? 0L : payOrder.getBizOrderNo(),
                "amount", payOrder.getAmount() == null ? 0 : payOrder.getAmount(),
                "userId", payOrder.getBizUserId() == null ? 0L : payOrder.getBizUserId(),
                "payOrderNo", String.valueOf(payOrder.getPayOrderNo()),
                "payChannel", payOrder.getPayChannelCode() == null ? "" : payOrder.getPayChannelCode(),
                "successTime", successTime == null ? "" : successTime.toString());
        outboxWriter.append("payment", String.valueOf(payOrder.getId()), "pay.success", JSON.toJSONString(payload));
    }

    /**
     * 关闭支付单（超时或渠道不存在）。
     */
    private void closeOrder(LambdaUpdateChainWrapper<PayOrder> update) {
        update.set(PayOrder::getStatus, PayStatus.TRADE_CLOSED.getValue()).update();
    }
}
