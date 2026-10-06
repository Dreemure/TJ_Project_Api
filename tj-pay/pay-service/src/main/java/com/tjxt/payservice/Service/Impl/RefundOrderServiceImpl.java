package com.tjxt.payservice.Service.Impl;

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
import com.tjxt.tjcommon.Autoconfigure.Redisson.Annotations.Lock;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import jakarta.annotation.Resource;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Map;

import static com.tjxt.paydomain.Constants.PayErrorInfo.INVALID_PAY_CHANNEL;

/**
 * <p>
 * 退款订单 服务实现类
 * </p>
 *
 * <p>迁移自老项目 {@code com.tianji.pay.service.impl.RefundOrderServiceImpl}，
 * 事务/幂等/状态机语义按老代码保留（老代码同样没有 {@code @Transactional}：退款是
 * "先落单 → 调渠道 → 回写结果"的异步长流程，中途失败要靠对账任务补偿，
 * 用事务包住反而会把已提交给渠道的请求回滚掉）。</p>
 *
 * <h3>相对老代码的修正（均为真 bug，已在代码处注明）</h3>
 * <ol>
 *   <li><b>把 {@code @Lock} 从私有方法挪到 public 的 {@link #applyRefund}</b>。
 *       老代码把 {@code @Lock(REFUND_APPLY)} 注在 <b>private 且被 this 自调用</b>的
 *       {@code checkIdempotent} 上，而 Spring AOP（{@link com.tjxt.tjcommon.Autoconfigure.Redisson.Aspect.LockAspect}
 *       用的是 {@code @Around("@annotation(...)")}）既不能代理 private 方法、也拦不住自调用，
 *       所以那把锁<b>从未生效</b>；而 {@code refund_order.biz_refund_order_no} 上只有普通索引、
 *       没有唯一约束，并发重复退款请求会真的插出两条退款单并重复退款。
 *       挪到入口方法后锁才真正生效（锁名 SpEL {@code #{refundApplyDTO.bizOrderNo}} 依赖的参数名
 *       与老方法一致，因此钥匙不变）。<b>行为差异</b>：并发场景下后来者会拿到
 *       "请求超时"（{@code LockStrategy.FAIL_AFTER_RETRY_TIMEOUT} 的默认行为），
 *       而不是像以前那样两条都放行。</li>
 *   <li>{@link #updateRefundStatus}：老代码直接 {@code .set(refundResponse.getSuccess(), ...)}
 *       对 {@code Boolean} 拆箱，渠道实现漏设 success 时会 NPE；改为 {@code Boolean.TRUE.equals(...)}，
 *       非空时行为完全一致。</li>
 *   <li>{@link #checkRefundOrder}：老代码 {@code refundResponse.getStatus().equals(...)} 会 NPE，
 *       且状态变化后<b>不管变成成功还是失败都发"退款成功"消息</b>，会让业务端把失败退款当成功。
 *       这里补判空，并按真实状态投递（与 {@code NotifyServiceImpl} 的回调路径保持一致）。</li>
 *   <li>{@link #queryRefundDetail}：0 是 DTO/proto 层的保留值，映射为「退款中」后再返回。</li>
 * </ol>
 *
 * <h3>⚠ {@code refund_order.status} 的取值口径（后人请勿照 DDL 注释改回去）</h3>
 * <p>{@code db/schema.sql} 对该列的注释是「0：未提交，1：退款中，2：退款失败，3：退款成功」，
 * 而代码实际使用的是 {@link RefundStatus}「0:未提交, 1:未知/进行中, <b>2:退款成功</b>, <b>3:退款失败</b>」
 * —— <b>2 与 3 的含义正好相反，DDL 注释是错的</b>。已核实的两条证据：
 * ① 全链路（{@code RefundOrder#success()/failed()}、本类、定时对账、
 * {@code RefundResponse#refundSuccess()}）都按枚举判定；
 * ② 线上 {@code refund_order} 存量数据中 {@code status=2} 的记录，其 {@code result_msg}
 * 是 'Business Failed'、'订单金额或退款金额与之前请求不一致' 这类失败文案。
 * 因此本类严格跟随枚举，**不要**按 DDL 注释把 2/3 调换。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RefundOrderServiceImpl extends ServiceImpl<RefundOrderMapper, RefundOrder> implements IRefundOrderService {

    /** 支付单服务：退款前必须先确认支付单存在且已支付成功 */
    private final IPayOrderService payOrderService;

    /** 消息发送助手（SCSt），发送「退款状态变更」事件给业务端（tj-trade） */
    private final StreamMqHelper mqHelper;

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
        updateRefundStatus(refundResponse, refundOrder.getId());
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
     */
    private void updateRefundStatus(RefundResponse refundResponse, Long id) {
        try {
            // Boolean.TRUE.equals 而非直接拆箱：渠道实现漏设 success 时不会 NPE（见类注释第 2 条）
            boolean success = Boolean.TRUE.equals(refundResponse.getSuccess());
            lambdaUpdate()
                    .set(success, RefundOrder::getStatus, refundResponse.getStatus())
                    .set(refundResponse.getAmount() != null, RefundOrder::getRefundAmount, refundResponse.getAmount())
                    .set(refundResponse.getChannel() != null, RefundOrder::getRefundChannel, refundResponse.getChannel())
                    .set(RefundOrder::getResultCode, refundResponse.getCode() == null ? "" : refundResponse.getCode())
                    .set(RefundOrder::getResultMsg, refundResponse.getMsg() == null ? "" : refundResponse.getMsg())
                    .eq(RefundOrder::getId, id)
                    .update();
        } catch (Exception e) {
            log.error("更新退款单状态发生异常", e);
        }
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
        updateRefundStatus(refundResponse, refundOrder.getId());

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
        updateRefundStatus(refundResponse, refundOrder.getId());

        // 4.发送MQ通知业务端
        //    ⚠ 老代码这里固定用 RefundResultDTO.success()，即使本次查到的是"退款失败"也发成功消息，
        //      会把业务端的退款单错误地标记为已退款。这里改为按真实状态投递，
        //      与 NotifyServiceImpl 的回调路径口径一致。
        mqHelper.send(
                MqConstants.Binding.REFUND_CHANGE_OUT,
                buildRefundChangeMessage(refundOrder, refundResponse.getStatus())
        );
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
