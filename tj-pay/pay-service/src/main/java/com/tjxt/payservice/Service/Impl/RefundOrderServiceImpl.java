package com.tjxt.payservice.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.paydomain.Constants.PayConstants;
import com.tjxt.paydomain.Constants.PayErrorInfo;
import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.payservice.Entity.PayOrder;
import com.tjxt.payservice.Entity.RefundOrder;
import com.tjxt.payservice.Mapper.RefundOrderMapper;
import com.tjxt.payservice.Service.IPayOrderService;
import com.tjxt.payservice.Service.IRefundOrderService;
import com.tjxt.payservice.Third.IPayService;
import com.tjxt.payservice.Third.Model.RefundResponse;
import com.tjxt.payservice.Third.Model.RefundStatus;
import com.tjxt.tjcommon.Autoconfigure.Mq.StreamMqHelper;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Autoconfigure.Redisson.Annotations.Lock;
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

import java.util.Map;

import static com.tjxt.paydomain.Constants.PayErrorInfo.INVALID_PAY_CHANNEL;

/**
 * 管理退款申请及对账，先落单再调渠道，失败记录留作补偿。
 * <p>申请入口使用分布式锁，状态更新带旧状态条件；未知渠道结果保持待确认。
 * <p>退款状态以 RefundStatus 为准：2 为成功、3 为失败，DDL 的旧注释不适用。
 */
@Slf4j
@Service
public class RefundOrderServiceImpl extends ServiceImpl<RefundOrderMapper, RefundOrder> implements IRefundOrderService {

    private static final int REFUND_NOTIFY_SUCCESS = 1;
    private static final int REFUND_NOTIFY_FAILED = 3;

    /** 支付单服务：退款前必须先确认支付单存在且已支付成功 */
    private final IPayOrderService payOrderService;

    /** 消息发送助手（SCSt），发送「退款状态变更」事件给业务端（tj-trade） */
    private final StreamMqHelper mqHelper;

    /** outbox 事件写入器：退款成功事件与退款单状态在同一事务内落库，由 OutboxRelay 异步投递 */
    private final OutboxWriter outboxWriter;

    /**
     * 事务模板：{@link #updateRefundStatus} 是私有方法、由本类 public 方法自调用，
     * {@code @Transactional} 无法被 Spring 代理拦截；用事务模板把「状态更新 + pay.refund.success
     * 事件」包进同一事务，同时避免把渠道 HTTP 调用（退款申请/查询）卷进长事务。
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * 构造注入：支付单服务、MQ、outbox、事务管理器均为必需依赖。
     * <p>不用 {@code @RequiredArgsConstructor} 是因为需要由事务管理器预先构建
     * {@link TransactionTemplate}（Boot 4.x 不再自动注册 TransactionTemplate Bean）。</p>
     */
    public RefundOrderServiceImpl(IPayOrderService payOrderService,
                                  StreamMqHelper mqHelper,
                                  OutboxWriter outboxWriter,
                                  PlatformTransactionManager transactionManager) {
        this.payOrderService = payOrderService;
        this.mqHelper = mqHelper;
        this.outboxWriter = outboxWriter;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * 渠道实现集合：Bean 名 = 渠道编码，见 {@code PayOrderServiceImpl#payServiceChannels}。
     */
    @Resource
    private Map<String, IPayService> payServiceChannels;

    @Override
    @Lock(name = PayConstants.RedisKeyFormatter.REFUND_APPLY, leaseTime = 10, autoUnlock = false)
    public RefundResultDTO applyRefund(RefundApplyDTO refundApplyDTO) {
        log.debug("准备申请退款，业务端退款订单号：{}", refundApplyDTO.getBizRefundOrderNo());
        // 1.幂等性校验（同一子订单只允许有一条退款单）
        RefundOrder refundOrder = checkIdempotent(refundApplyDTO);
        if (refundOrder == null) {
            // 为 null 说明退款处理中，无需重新申请，返回「退款中」
            return RefundResultDTO.running().msg("退款执行中").build();
        }
        // 2.获取支付渠道
        IPayService payService = payServiceChannels.get(refundOrder.getPayChannelCode());
        if (payService == null) {
            log.error("退款异常，支付渠道不存在，业务单号：{}", refundApplyDTO.getBizOrderNo());
            throw new BadRequestException(INVALID_PAY_CHANNEL);
        }
        // 3.尝试退款（out_refund_no 用的是本地退款单号，渠道侧据此天然幂等）
        RefundResponse refundResponse = payService.refundOrder(
                refundOrder.getPayOrderNo().toString(), refundOrder.getRefundOrderNo().toString(),
                refundOrder.getRefundAmount(), refundOrder.getTotalAmount());
        // 4.更新退款结果到数据库
        updateRefundStatus(refundResponse, refundOrder);
        // 5.返回退款申请结果
        RefundResultDTO refundResultDTO = transferRefundResult(refundResponse);
        refundResultDTO.setBizRefundOrderId(refundOrder.getBizRefundOrderNo());
        refundResultDTO.setBizPayOrderId(refundOrder.getBizOrderNo());
        refundResultDTO.setRefundOrderNo(refundOrder.getRefundOrderNo());
        return refundResultDTO;
    }

    /**
     * 把渠道退款结果写回退款单。
     * <p>与老代码一致：只有渠道明确"请求受理成功"（{@code success=true}）时才写状态，
     * 避免把渠道的失败响应误当成退款终态；结果码/结果信息无论如何都落库，便于排障。
     * try/catch 吞异常是有意为之：渠道已经受理，结果落库失败不应让调用方以为退款没提交。</p>
     * <p>outbox 接入后语义微调：状态更新与 pay.refund.success 事件在同一事务里，
     * 事件写入失败会整体回滚（状态保持未知/未提交，由对账补偿重试），
     * 不会出现「状态已成功但事件永久丢失」。</p>
     */
    private void updateRefundStatus(RefundResponse refundResponse, RefundOrder refundOrder) {
        try {
            // 本方法是 private 且由本类 public 方法自调用，@Transactional 不生效；
            // 用事务模板把「状态更新 + outbox 事件」包进同一事务。
            transactionTemplate.executeWithoutResult(status -> {
                // Boolean.TRUE.equals 而非直接拆箱：渠道实现漏设 success 时不会 NPE（见类注释第 2 条）
                boolean success = Boolean.TRUE.equals(refundResponse.getSuccess());
                boolean updated = lambdaUpdate()
                        .set(success, RefundOrder::getStatus, refundResponse.getStatus())
                        .set(refundResponse.getAmount() != null, RefundOrder::getRefundAmount, refundResponse.getAmount())
                        .set(refundResponse.getChannel() != null, RefundOrder::getRefundChannel, refundResponse.getChannel())
                        .set(RefundOrder::getResultCode, refundResponse.getCode() == null ? "" : refundResponse.getCode())
                        .set(RefundOrder::getResultMsg, refundResponse.getMsg() == null ? "" : refundResponse.getMsg())
                        .eq(RefundOrder::getId, refundOrder.getId())
                        .update();
                // ===== outbox 接入：退款成功事件（主动退款/查询/对账三条内部路径） =====
                // 原逻辑未改动，只在 DB 写成功之后追加；append 失败会随事务一起回滚。
                if (updated && Boolean.TRUE.equals(refundResponse.getSuccess()) && refundResponse.refundSuccess()) {
                    appendRefundSuccessEvent(
                            refundOrder,
                            refundResponse.getAmount() != null ? refundResponse.getAmount() : refundOrder.getRefundAmount(),
                            refundResponse.getChannel() != null ? refundResponse.getChannel() : refundOrder.getRefundChannel());
                }
            });
        } catch (Exception e) {
            log.error("更新退款单状态发生异常", e);
        }
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public boolean markRefundStatusFromNotify(RefundOrder refundOrder, RefundStatus status, String channel) {
        // 退款回调入口：带旧状态条件 = 乐观锁，并发下只有一个能成功（原逻辑内联在
        // NotifyServiceImpl#checkRefundData，迁到本方法是为了让「状态更新 + outbox 事件」
        // 落在同一事务里，并且经 Spring 代理调用时 @Transactional 生效）。
        boolean updated = lambdaUpdate()
                .set(RefundOrder::getStatus, status.getValue())
                .set(StringUtils.isNotBlank(channel), RefundOrder::getRefundChannel, channel)
                .eq(RefundOrder::getId, refundOrder.getId())
                .eq(RefundOrder::getStatus, refundOrder.getStatus())
                .update();
        // ===== outbox 接入：退款成功事件（渠道回调路径） =====
        // 原逻辑未改动，只在 DB 写成功之后追加：append 失败会随 @Transactional 一起回滚，
        // 保证「退款单状态 + pay.refund.success 事件」同生共死；payload 只放非敏感字段。
        if (updated && RefundStatus.SUCCESS == status) {
            appendRefundSuccessEvent(refundOrder, refundOrder.getRefundAmount(),
                    channel != null ? channel : refundOrder.getRefundChannel());
        }
        return updated;
    }

    /**
     * 追加「退款成功」outbox 事件。
     * <p>payload 只放非敏感字段：业务订单号、业务端子订单号、退款单号、退款金额（分）、
     * 支付用户 id（从支付单取）、支付渠道、退款渠道、退款完成时间；不含姓名、手机号等个人信息。</p>
     */
    private void appendRefundSuccessEvent(RefundOrder refundOrder, Integer refundAmount, String refundChannel) {
        PayOrder payOrder = payOrderService.queryByPayOrderNo(refundOrder.getPayOrderNo());
        Map<String, Object> payload = Map.of(
                "bizOrderNo", refundOrder.getBizOrderNo() == null ? 0L : refundOrder.getBizOrderNo(),
                "bizRefundOrderNo", refundOrder.getBizRefundOrderNo() == null ? 0L : refundOrder.getBizRefundOrderNo(),
                "refundOrderNo", String.valueOf(refundOrder.getRefundOrderNo()),
                "amount", refundAmount == null ? 0 : refundAmount,
                "userId", payOrder == null || payOrder.getBizUserId() == null ? 0L : payOrder.getBizUserId(),
                "payChannel", refundOrder.getPayChannelCode() == null ? "" : refundOrder.getPayChannelCode(),
                "refundChannel", refundChannel == null ? "" : refundChannel,
                "refundedAt", java.time.LocalDateTime.now().toString());
        outboxWriter.append("payment", String.valueOf(refundOrder.getId()), "pay.refund.success",
                JSON.toJSONString(payload));
    }

    /**
     * 退款幂等校验：定位/创建退款单。
     *
     * <p><b>注意本方法不再挂 {@code @Lock}</b>：老代码把锁加在这里，但它是 private
     * 且由 {@code applyRefund} 自调用，Spring AOP 无法拦截（private 不能被 CGLIB 覆写，
     * 自调用也不经过代理），锁实际从未生效。锁已上移到 public 的 {@link #applyRefund}，
     * 钥匙（SpEL 依赖的参数名 {@code refundApplyDTO}）与老代码一致。详见类注释第 1 条。</p>
     *
     * @return 可继续提交退款的退款单；<b>null 表示退款正在进行中，调用方不应重复提交</b>
     */
    private RefundOrder checkIdempotent(RefundApplyDTO refundApplyDTO) {
        // 1.查询出退款单对应的支付单
        PayOrder payOrder = payOrderService.queryByBizOrderNo(refundApplyDTO.getBizOrderNo());
        if (payOrder == null) {
            // 支付单为空，无法退款
            throw new BizIllegalException(PayErrorInfo.PAY_ORDER_NOT_FOUND);
        }
        // 2.判断是否已经支付成功（未支付的订单不允许退款）
        if (!payOrder.success()) {
            // 订单尚未支付，无法退款
            throw new BizIllegalException(PayErrorInfo.PAY_ORDER_NOT_SUCCESS);
        }

        // 3.查询当前子订单是否已经有退款单（biz_refund_order_no 是幂等键）
        RefundOrder oldRefundOrder = queryByBizRefundOrder(refundApplyDTO.getBizRefundOrderNo());
        // 3.1.判断是否为空
        if (oldRefundOrder == null) {
            // 本订单第一次退款，需要生成新退款单
            RefundOrder refundOrder = BeanUtils.toBean(refundApplyDTO, RefundOrder.class);
            refundOrder.setRefundOrderNo(IdWorker.getId());
            // ⚠ 老代码这里用「退款金额 == 订单金额」判定 is_split，字面含义正好相反
            //    （相等其实代表"全额退款"）。该字段在本服务内没有任何读取方，
            //    为不改动存量数据语义，这里保持 1:1，仅在报告中标注疑似问题。
            refundOrder.setIsSplit(payOrder.getAmount().equals(refundApplyDTO.getRefundAmount()));
            refundOrder.setPayOrderNo(payOrder.getPayOrderNo());
            refundOrder.setTotalAmount(payOrder.getAmount());
            refundOrder.setPayChannelCode(payOrder.getPayChannelCode());
            // 状态保持数据库默认值 0（NOT_COMMIT），后续按渠道结果扭转为 1/2/3
            save(refundOrder);
            return refundOrder;
        }

        // 3.2.判断退款是否已经成功，如果成功不能退款
        if (oldRefundOrder.success()) {
            throw new BizIllegalException(PayErrorInfo.REPEAT_REFUND_ORDER);
        }

        // 3.3.判断退款是否已经失败，如果失败直接结束
        if (oldRefundOrder.failed()) {
            throw new BizIllegalException(PayErrorInfo.REFUND_FAILED);
        }

        // 3.4.退款请求未提交，重新提交（此时允许修正退款金额）
        if (oldRefundOrder.notCommit()) {
            // 需要先更新退款数据
            oldRefundOrder.setRefundAmount(refundApplyDTO.getRefundAmount());
            updateById(oldRefundOrder);
            return oldRefundOrder;
        }

        // 3.5.退款正在进行中（UN_KNOWN），什么都不做
        return null;
    }

    /**
     * 按业务端子订单id查询退款单（退款幂等键）。
     */
    private RefundOrder queryByBizRefundOrder(Long bizRefundOrderId) {
        return lambdaQuery()
                .eq(RefundOrder::getBizRefundOrderNo, bizRefundOrderId)
                .one();
    }

    @Override
    public RefundResultDTO queryRefundResult(Long bizRefundOrderId) {
        // 1.查询退款单
        RefundOrder refundOrder = queryByBizRefundOrder(bizRefundOrderId);
        // 2.判断是否为空（返回 null：DTO/proto 层约定 status=0 表示"无有效结果"，调用方会降级）
        if (refundOrder == null) {
            return null;
        }
        // 3.判断退款单是否退款成功
        if (refundOrder.success()) {
            return RefundResultDTO.success()
                    .refundOrderNo(refundOrder.getRefundOrderNo())
                    .bizPayOrderId(refundOrder.getBizOrderNo())
                    .bizRefundOrderId(refundOrder.getBizRefundOrderNo())
                    .refundChannel(refundOrder.getRefundChannel())
                    .build();
        }
        // 4.判断退款单是否退款失败
        if (refundOrder.failed()) {
            return RefundResultDTO.failed()
                    .msg(refundOrder.getResultMsg())
                    .refundOrderNo(refundOrder.getRefundOrderNo())
                    .build();
        }
        // 5.退款状态未知（退款中），需要去第三方查询，选择查询渠道
        IPayService payService = payServiceChannels.get(refundOrder.getPayChannelCode());
        if (payService == null) {
            log.error("退款异常，支付渠道不存在，业务单号：{}", bizRefundOrderId);
            throw new BadRequestException(INVALID_PAY_CHANNEL);
        }
        // 6.去第三方查询一下
        RefundResponse refundResponse = payService.queryRefundStatus(
                refundOrder.getPayOrderNo().toString(), refundOrder.getRefundOrderNo().toString());
        // 6.1.更新数据库退款单状态
        updateRefundStatus(refundResponse, refundOrder);

        // 6.2.返回结果
        RefundResultDTO refundResultDTO = transferRefundResult(refundResponse);
        refundResultDTO.setRefundOrderNo(refundOrder.getRefundOrderNo());
        refundResultDTO.setBizRefundOrderId(bizRefundOrderId);
        return refundResultDTO;
    }

    @Override
    public RefundOrder queryByRefundOrderNo(Long refundOrderNo) {
        return lambdaQuery()
                .eq(RefundOrder::getRefundOrderNo, refundOrderNo)
                .one();
    }

    @Override
    public PageDTO<RefundOrder> queryRefundingOrderByPage(int pageNo, int size) {
        // 1.分页和排序条件
        Page<RefundOrder> page = new Page<>(pageNo, size);
        // MyBatis-Plus 3.5.17 已移除 new OrderItem(column, asc) 构造器，改用静态工厂
        page.addOrder(OrderItem.asc("id"));
        // 2.查询（只查「结果未知」的单子：成功/失败都是终态，不需要对账）
        Page<RefundOrder> result = lambdaQuery()
                .eq(RefundOrder::getStatus, RefundStatus.UN_KNOWN.getValue())
                .page(page);
        return PageDTO.of(result);
    }

    @Override
    public PageDTO<RefundOrder> queryNotifyPendingByPage(int pageNo, int size) {
        Page<RefundOrder> page = new Page<>(pageNo, size);
        page.addOrder(OrderItem.asc("id"));
        Page<RefundOrder> result = lambdaQuery()
                .in(RefundOrder::getStatus, RefundStatus.SUCCESS.getValue(), RefundStatus.FAILED.getValue())
                .ne(RefundOrder::getNotifyStatus, REFUND_NOTIFY_SUCCESS)
                .lt(RefundOrder::getNotifyFailedTimes, 10)
                .page(page);
        return PageDTO.of(result);
    }

    @Override
    public boolean markNotifyDelivered(Long id) {
        return lambdaUpdate()
                .set(RefundOrder::getNotifyStatus, REFUND_NOTIFY_SUCCESS)
                .eq(RefundOrder::getId, id)
                .ne(RefundOrder::getNotifyStatus, REFUND_NOTIFY_SUCCESS)
                .update();
    }

    @Override
    public boolean markNotifyFailed(Long id) {
        return lambdaUpdate()
                .set(RefundOrder::getNotifyStatus, REFUND_NOTIFY_FAILED)
                .setSql("notify_failed_times = COALESCE(notify_failed_times, 0) + 1")
                .eq(RefundOrder::getId, id)
                .ne(RefundOrder::getNotifyStatus, REFUND_NOTIFY_SUCCESS)
                .update();
    }

    @Override
    public void retryNotify(RefundOrder refundOrder) {
        boolean sent = mqHelper.send(
                MqConstants.Binding.REFUND_CHANGE_OUT,
                buildRefundChangeMessage(refundOrder, refundOrder.getStatus()));
        if (sent) {
            markNotifyDelivered(refundOrder.getId());
        } else {
            markNotifyFailed(refundOrder.getId());
        }
    }

    @Override
    public void checkRefundOrder(RefundOrder refundOrder) {
        // 1.获取退款渠道
        String payChannelCode = refundOrder.getPayChannelCode();
        IPayService payService = payServiceChannels.get(payChannelCode);
        if (payService == null) {
            log.error("支付渠道不存在，退款单号：{}", refundOrder.getId());
            // 异常订单，直接置为退款失败（没有渠道能查，永远无法推进）
            closeOrder(refundOrder.getId());
            return;
        }
        // 2.查询退款状态
        RefundResponse refundResponse = payService.queryRefundStatus(
                refundOrder.getPayOrderNo().toString(), refundOrder.getRefundOrderNo().toString());

        // ⚠ 老代码直接 refundResponse.getStatus().equals(...)，渠道返回 null 时会 NPE；
        //    这里补判空：拿不到状态就当作"状态未知"，不做任何处理。
        if (refundResponse.getStatus() == null
                || refundResponse.getStatus().equals(refundOrder.getStatus())) {
            // 退款状态没有变化（或渠道没给状态），不做处理
            return;
        }

        // 3.更新数据库退款单状态
        updateRefundStatus(refundResponse, refundOrder);

        // 4.发送MQ通知业务端
        //    ⚠ 老代码这里固定用 RefundResultDTO.success()，即使本次查到的是"退款失败"也发成功消息，
        //      会把业务端的退款单错误地标记为已退款。这里改为按真实状态投递，
        //      与 NotifyServiceImpl 的回调路径口径一致。
        boolean sent = mqHelper.send(
                MqConstants.Binding.REFUND_CHANGE_OUT,
                buildRefundChangeMessage(refundOrder, refundResponse.getStatus())
        );
        if (sent) {
            markNotifyDelivered(refundOrder.getId());
        } else {
            markNotifyFailed(refundOrder.getId());
        }
    }

    @Override
    public RefundResultDTO queryRefundDetail(Long bizRefundOrderId) {
        // 1.查询退款单
        RefundOrder refundOrder = queryByBizRefundOrder(bizRefundOrderId);
        // 2.判断是否为空
        if (refundOrder == null) {
            throw new BadRequestException(PayErrorInfo.REFUND_ORDER_NOT_FOUND);
        }
        // 3.返回结果
        //    ⚠ 老代码直接回填库里的 status；但 0（未提交）在 DTO/proto 层是保留值
        //      （客户端会判定为"无有效结果"），因此映射为「退款中」后再返回。
        return RefundResultDTO.builder()
                .status(RefundStatus.NOT_COMMIT.equalsValue(refundOrder.getStatus())
                        ? RefundResultDTO.RUNNING : refundOrder.getStatus())
                .msg(refundOrder.getResultMsg())
                .bizRefundOrderId(bizRefundOrderId)
                .bizPayOrderId(refundOrder.getBizOrderNo())
                .payOrderNo(refundOrder.getPayOrderNo())
                .refundOrderNo(refundOrder.getRefundOrderNo())
                .payChannel(refundOrder.getRefundChannel())
                .build();
    }

    /**
     * 关闭退款单（没有可用渠道时）。
     */
    private void closeOrder(Long id) {
        RefundOrder refundOrder = new RefundOrder();
        refundOrder.setId(id);
        refundOrder.setStatus(RefundStatus.FAILED.getValue());
        updateById(refundOrder);
    }

    /**
     * 组装「退款状态变更」MQ 消息体。
     *
     * @param refundOrder 退款单
     * @param status      归一化后的退款状态（{@link RefundStatus} 的数值）
     * @return 与老项目字段一致的消息体
     */
    private RefundResultDTO buildRefundChangeMessage(RefundOrder refundOrder, Integer status) {
        int dtoStatus;
        if (RefundStatus.SUCCESS.equalsValue(status)) {
            dtoStatus = RefundResultDTO.SUCCESS;
        } else if (RefundStatus.FAILED.equalsValue(status)) {
            dtoStatus = RefundResultDTO.FAILED;
        } else {
            // 未提交/结果未知都属于"还在路上"，回「退款中」
            dtoStatus = RefundResultDTO.RUNNING;
        }
        return RefundResultDTO.builder()
                .status(dtoStatus)
                .refundOrderNo(refundOrder.getRefundOrderNo())
                .bizPayOrderId(refundOrder.getBizOrderNo())
                .bizRefundOrderId(refundOrder.getBizRefundOrderNo())
                .refundChannel(refundOrder.getRefundChannel())
                .build();
    }

    /**
     * 把渠道退款结果转换成对外的退款结果。
     */
    private RefundResultDTO transferRefundResult(RefundResponse refundResponse) {
        // !Boolean.TRUE.equals(...) 而非直接拆箱：避免渠道漏设 success 时 NPE（见类注释第 2 条）
        if (!Boolean.TRUE.equals(refundResponse.getSuccess())) {
            return RefundResultDTO.failed()
                    .msg(refundResponse.getMsg()).refundChannel(refundResponse.getChannel()).build();
        }
        if (refundResponse.refundSuccess()) {
            return RefundResultDTO.success().refundChannel(refundResponse.getChannel()).build();
        }
        return RefundResultDTO.running()
                .msg(refundResponse.getMsg()).refundChannel(refundResponse.getChannel()).build();
    }
}
