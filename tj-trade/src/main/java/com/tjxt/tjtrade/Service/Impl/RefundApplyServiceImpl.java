package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Constants.Constant;
import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Constants.MqConstants;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.AssertUtils;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.RoleCache;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.payapi.Client.PayGrpcClient;
import com.tjxt.paydomain.Constants.PayChannel;
import com.tjxt.paydomain.Constants.RefundChannelEnum;
import com.tjxt.paydomain.Model.Dto.RefundApplyDTO;
import com.tjxt.paydomain.Model.Dto.RefundResultDTO;
import com.tjxt.tjtrade.Constants.TradeMqConstants;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Entity.RefundApply;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Enums.RefundStatus;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Mapper.RefundApplyMapper;
import com.tjxt.tjtrade.Model.Dto.ApproveFormDTO;
import com.tjxt.tjtrade.Model.Dto.RefundCancelDTO;
import com.tjxt.tjtrade.Model.Dto.RefundFormDTO;
import com.tjxt.tjtrade.Model.Query.RefundApplyPageQuery;
import com.tjxt.tjtrade.Model.Vo.RefundApplyPageVO;
import com.tjxt.tjtrade.Model.Vo.RefundApplyVO;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import com.tjxt.tjtrade.Service.IRefundApplyService;
import com.tjxt.tjtrade.Utils.OwnerGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.tjxt.tjtrade.Constants.TradeErrorInfo.FREE_COURSE_CANNOT_REFUND;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.NO_AUTH_REFUND;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_CANNOT_REFUND;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_NOT_EXISTS;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.REFUND_APPROVED;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.REFUND_IN_PROGRESS;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.REFUND_NOT_EXISTS;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.REFUND_TOO_MANY_TIMES;
import static com.tjxt.tjtrade.Enums.RefundStatus.AGREE;
import static com.tjxt.tjtrade.Enums.RefundStatus.REJECT;

/**
 * 校验并提交退款申请。
 * <p>跨服务只读查询可按约定降级，退款写操作失败须向上抛出。
 */
@Slf4j
@Service
public class RefundApplyServiceImpl extends ServiceImpl<RefundApplyMapper, RefundApply> implements IRefundApplyService {

    private final OrderMapper orderMapper;
    private final IOrderDetailService detailService;
    private final UserGrpcClient userClient;
    /**
     * 支付服务 gRPC 客户端。
     * <p>Bean 由 pay-api 的 {@code PayClientConfiguration} 自动装配提供（通道名 {@code pay-service}），
     * 一定存在，因此直接构造器注入，不再用 {@code ObjectProvider} 兜底。
     * 客户端自身已收敛降级：调用失败返回 {@code null}，所以下面每个返回值仍必须判空。</p>
     */
    private final PayGrpcClient payClient;
    private final RoleCache roleCache;
    /** 退款专用线程池（对应 {@code ThreadPoolConfig#sendRefundRequestExecutor}） */
    private final ThreadPoolTaskExecutor sendRefundRequestExecutor;
    /**
     * outbox 写入端：退款成功事件与退款状态迁移同事务落库，提交后由 tj-common 的
     * {@code OutboxRelay} 异步投递（本服务不再直接发 MQ）。
     */
    private final OutboxWriter outboxWriter;
    /** 站内通知 gRPC 客户端（message-api 自动装配；兼容测试构造器可为空） */
    private final MessageGrpcClient messageClient;

    @Autowired
    public RefundApplyServiceImpl(
            OrderMapper orderMapper,
            IOrderDetailService detailService,
            UserGrpcClient userClient,
            PayGrpcClient payClient,
            RoleCache roleCache,
            @Qualifier("sendRefundRequestExecutor") ThreadPoolTaskExecutor sendRefundRequestExecutor,
            OutboxWriter outboxWriter,
            @Autowired(required = false) MessageGrpcClient messageClient) {
        this.orderMapper = orderMapper;
        this.detailService = detailService;
        this.userClient = userClient;
        this.payClient = payClient;
        this.roleCache = roleCache;
        this.sendRefundRequestExecutor = sendRefundRequestExecutor;
        this.outboxWriter = outboxWriter;
        this.messageClient = messageClient;
    }

    /** 兼容旧 7 参构造调用（如仅测 outbox 的单元测试） */
    public RefundApplyServiceImpl(
            OrderMapper orderMapper,
            IOrderDetailService detailService,
            UserGrpcClient userClient,
            PayGrpcClient payClient,
            RoleCache roleCache,
            ThreadPoolTaskExecutor sendRefundRequestExecutor,
            OutboxWriter outboxWriter) {
        this(orderMapper, detailService, userClient, payClient, roleCache, sendRefundRequestExecutor, outboxWriter, null);
    }

    @Override
    public List<RefundApply> queryByDetailId(Long id) {
        // 1.根据id倒序查询，最新的退款申请在最前面
        List<RefundApply> list = baseMapper.queryByDetailId(id);
        // 2.判空
        if (CollUtils.isEmpty(list)) {
            return CollUtils.emptyList();
        }
        return list;
    }

    @Override
    @Transactional
    public void applyRefund(RefundFormDTO refundFormDTO) {
        Long userId = UserContext.getUser();
        // 1.查询订单明细
        OrderDetail detail = detailService.getBaseMapper().selectById(refundFormDTO.getOrderDetailId());
        if (detail == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        if (detail.getRealPayAmount() != null && detail.getRealPayAmount() == 0) {
            // 免费课程不能退款
            throw new BadRequestException(FREE_COURSE_CANNOT_REFUND);
        }
        // 2.查询订单
        Order order = orderMapper.getById(detail.getOrderId());
        if (order == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        if (!(OrderStatus.PAYED.equalsValue(order.getStatus()) || OrderStatus.REFUNDED.equalsValue(order.getStatus()))) {
            // 订单状态未支付或已经完结，不能退款
            throw new BizIllegalException(ORDER_CANNOT_REFUND);
        }

        // 3.查询申请人信息（写操作：取不到用户信息必须拦住）
        UserDTO userDTO = userClient.queryUserById(userId);
        AssertUtils.isNotNull(userDTO, ErrorInfo.Msg.USER_NOT_EXISTS);
        boolean isStudent = UserType.STUDENT.equalsValue(userDTO.getType());
        if (!userId.equals(detail.getUserId()) && isStudent) {
            // 申请人不是订单中的用户，并且申请人也不是后台管理员，直接报错
            throw new BizIllegalException(NO_AUTH_REFUND);
        }

        // 4.查询已经申请的退款次数
        List<RefundApply> refundApplies = queryByDetailId(refundFormDTO.getOrderDetailId());
        if (isStudent && refundApplies.size() >= 2) {
            throw new BizIllegalException(REFUND_TOO_MANY_TIMES);
        }
        // 5.判断最近一次退款的状态，如果退款在进行中，直接返回
        if (CollUtils.isNotEmpty(refundApplies) && RefundStatus.inProgress(refundApplies.get(0).getStatus())) {
            throw new BizIllegalException(REFUND_IN_PROGRESS);
        }

        // 6.提交退款申请
        RefundApply refundApply = new RefundApply();
        refundApply.setOrderDetailId(detail.getId()); //订单明细id
        refundApply.setOrderId(detail.getOrderId()); //订单id
        refundApply.setUserId(detail.getUserId()); //退款订单所属人
        refundApply.setRefundAmount(detail.getRealPayAmount()); //退款金额
        refundApply.setRefundReason(refundFormDTO.getRefundReason()); //退款原因
        refundApply.setQuestionDesc(refundFormDTO.getQuestionDesc()); //退款问题说明
        refundApply.setCreater(userId); //申请人id
        if (isStudent) {
            refundApply.setMessage("用户申请退款");
            refundApply.setStatus(RefundStatus.UN_APPROVE.getValue());
        } else {
            refundApply.setMessage("管理员直接退款");
            refundApply.setStatus(AGREE.getValue());
        }
        boolean success = save(refundApply);
        if (!success) {
            // 退款申请失败
            throw new DbException(ErrorInfo.Msg.DB_SAVE_EXCEPTION);
        }
        // 7.更新订单状态
        Order o = new Order();
        o.setId(refundApply.getOrderId());
        o.setStatus(OrderStatus.REFUNDED.getValue());
        o.setRefundTime(LocalDateTime.now());
        o.setMessage(isStudent ? "学员申请退款" : "管理员直接退款");
        int count = orderMapper.updateById(o);
        if (count < 1) {
            // 退款申请失败
            throw new DbException(ErrorInfo.Msg.DB_SAVE_EXCEPTION);
        }
        // 8.更新订单详情状态
        OrderDetail d = new OrderDetail();
        d.setId(detail.getId());
        d.setStatus(OrderStatus.REFUNDED.getValue());
        d.setRefundStatus(refundApply.getStatus());
        detailService.updateById(d);
        // 9.如果是管理员申请的，立刻异步发送退款请求
        if (!isStudent) {
            sendRefundRequestAsync(refundApply);
        }
    }

    @Override
    public PageDTO<RefundApplyPageVO> queryRefundApplyByPage(RefundApplyPageQuery q) {
        // 1.分页和排序条件
        Page<RefundApply> p = searchRefundApply(q);

        // 2.数据处理
        List<RefundApply> records = p.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(p);
        }
        // 3.获取用户信息
        Map<Long, UserDTO> userMap = getRefundUserInfo(records);
        // 4.vo转换
        List<RefundApplyPageVO> list = new ArrayList<>(records.size());
        for (RefundApply r : records) {
            RefundApplyPageVO v = BeanUtils.copyBean(r, RefundApplyPageVO.class);
            list.add(v);
            // 4.1.申请人
            UserDTO u = userMap.get(r.getCreater());
            v.setProposerName(roleCache.exchangeRoleName(u));
            v.setProposerMobile(u == null ? null : u.getCellPhone());
            // 4.2.审批人
            v.setApproverName(roleCache.exchangeRoleName(userMap.get(r.getApprover())));
            // 4.3.退款状态
            v.setRefundStatusDesc(RefundStatus.desc(r.getStatus()));
            if (RefundStatus.SUCCESS.equalsValue(r.getStatus())) {
                v.setRefundSuccessTime(r.getFinishTime());
            }
        }
        return PageDTO.of(p, list);
    }

    /** 按条件分页搜索退款申请 */
    private Page<RefundApply> searchRefundApply(RefundApplyPageQuery q) {
        Integer refundStatus = q.getRefundStatus();
        String defaultSortBy = "id";
        boolean isAsc = true;
        if (refundStatus != null) {
            if (RefundStatus.UN_APPROVE.equalsValue(refundStatus)) {
                // 待审批的按申请时间正序（先来先审）
                defaultSortBy = Constant.DATA_FIELD_NAME_CREATE_TIME;
            } else {
                // 其它状态按审批时间倒序
                defaultSortBy = "approve_time";
                isAsc = false;
            }
        }
        Page<RefundApply> p = q.toMpPage(defaultSortBy, isAsc);

        // 2.学生条件（手机号 → 用户id，gRPC 降级返回 null 时等同于查不到）
        Long userId = null;
        if (StringUtils.isNotBlank(q.getMobile())) {
            userId = userClient.exchangeUserIdWithPhone(q.getMobile());
            if (userId == null) {
                // 学生不存在，则返回空数据
                return new Page<>(0, 0);
            }
        }

        // 3.分页搜索
        return lambdaQuery()
                .eq(q.getId() != null, RefundApply::getId, q.getId())
                .eq(refundStatus != null, RefundApply::getStatus, refundStatus)
                .eq(q.getOrderDetailId() != null, RefundApply::getOrderDetailId, q.getOrderDetailId())
                .eq(q.getOrderId() != null, RefundApply::getOrderId, q.getOrderId())
                .eq(userId != null, RefundApply::getUserId, userId)
                .ge(q.getApplyStartTime() != null, RefundApply::getCreateTime, q.getApplyStartTime())
                .le(q.getApplyEndTime() != null, RefundApply::getCreateTime, q.getApplyEndTime())
                .page(p);
    }

    /**
     * 批量取退款单相关的用户信息（申请人 + 审批人）。
     * <p>与老项目的差异：老代码在 {@code userDTOS.size() != uIds.size()} 时直接抛
     * "用户数据有误"。gRPC 客户端在用户服务不可用时降级返回空集合，照抄会把一次远程抖动
     * 变成整个管理端列表 500，因此这里改为告警 + 空 map，页面照常渲染（名称显示 "--"）。</p>
     */
    private Map<Long, UserDTO> getRefundUserInfo(List<RefundApply> records) {
        Set<Long> uIds = new HashSet<>();
        for (RefundApply record : records) {
            uIds.add(record.getCreater());
            uIds.add(record.getApprover());
        }
        uIds.remove(null);
        List<UserDTO> userDTOS = userClient.queryUserByIds(uIds);
        if (CollUtils.isEmpty(userDTOS)) {
            log.warn("查询退款申请人/审批人信息为空，userIds={}", uIds);
            return new HashMap<>();
        }
        return userDTOS.stream().collect(Collectors.toMap(UserDTO::getId, u -> u, (a, b) -> a));
    }

    @Override
    public RefundApplyVO queryRefundDetailById(Long id) {
        // 1.查询退款数据
        RefundApply apply = getById(id);
        if (apply == null) {
            throw new BadRequestException(REFUND_NOT_EXISTS);
        }
        // 2.转换VO
        RefundApplyVO vo = BeanUtils.copyBean(apply, RefundApplyVO.class);

        // 3.查询订单信息及交易流水
        Order order = orderMapper.getById(apply.getOrderId());
        if (order == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        vo.setPayOrderNo(order.getPayOrderNo());
        vo.setPayChannel(PayChannel.desc(order.getPayChannel()));
        vo.setRefundChannel(RefundChannelEnum.desc(apply.getRefundChannel()));
        vo.setOrderTime(order.getCreateTime());
        vo.setPaySuccessTime(order.getPayTime());

        // 4.用户信息
        Set<Long> uIds = new HashSet<>(2);
        uIds.add(apply.getUserId());
        uIds.add(apply.getCreater());
        uIds.remove(null);
        // 4.1.远程查询（降级为空集合时只告警）
        List<UserDTO> userDTOS = userClient.queryUserByIds(uIds);
        Map<Long, UserDTO> userMap = CollUtils.isEmpty(userDTOS)
                ? new HashMap<>()
                : userDTOS.stream().collect(Collectors.toMap(UserDTO::getId, u -> u, (a, b) -> a));
        if (userMap.isEmpty()) {
            log.warn("查询退款详情时未能取到用户信息，userIds={}", uIds);
        }
        // 4.2.学员
        UserDTO student = userMap.get(apply.getUserId());
        vo.setStudentName(roleCache.exchangeRoleName(student));
        vo.setMobile(student == null ? null : student.getCellPhone());
        // 4.3.申请人
        vo.setRefundProposerName(roleCache.exchangeRoleName(userMap.get(apply.getCreater())));

        // 5.订单详情
        OrderDetail detail = detailService.getBaseMapper().selectById(apply.getOrderDetailId());
        if (detail == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        vo.setName(detail.getName());
        vo.setPrice(detail.getPrice());
        vo.setRealPayAmount(detail.getRealPayAmount());
        vo.setDiscountAmount(detail.getDiscountAmount());

        return vo;
    }

    @Override
    public RefundApplyVO queryMyRefundDetailByDetailId(Long detailId) {
        List<RefundApply> applies = queryByDetailId(detailId);
        if (CollUtils.isEmpty(applies)) {
            return null;
        }
        RefundApply apply = applies.get(0);
        OwnerGuard.requireOwner(apply.getUserId(), REFUND_NOT_EXISTS);
        return queryRefundDetailById(apply.getId());
    }

    @Override
    public RefundApplyVO nextRefundApplyToApprove() {
        // 1.查询一个待处理的申请单
        Long id = baseMapper.nextRefundApplyToApprove();
        // 2.没有待审批的申请，返回 null（老代码会把 null 传给 getById 而报错）
        if (id == null) {
            return null;
        }
        // 3.查询数据并返回
        return queryRefundDetailById(id);
    }

    @Override
    @Transactional
    public void approveRefundApply(ApproveFormDTO approveDTO) {
        // 1.查询申请
        RefundApply apply = getById(approveDTO.getId());
        if (apply == null) {
            throw new BadRequestException(REFUND_NOT_EXISTS);
        }
        // 2.判断状态
        if (!RefundStatus.UN_APPROVE.equalsValue(apply.getStatus())) {
            // 已审批订单，无法再次审批
            throw new BadRequestException(REFUND_APPROVED);
        }
        // 3.更新数据
        boolean agree = approveDTO.getApproveType() != null && approveDTO.getApproveType() == 1;
        RefundApply r = new RefundApply();
        r.setId(apply.getId());
        r.setApprover(UserContext.getUser());
        r.setStatus(agree ? AGREE.getValue() : REJECT.getValue());
        r.setApproveTime(LocalDateTime.now());
        r.setApproveOpinion(approveDTO.getApproveOpinion());
        r.setRemark(approveDTO.getRemark());
        r.setMessage(RefundStatus.desc(r.getStatus()));
        boolean success = updateById(r);

        if (!success) {
            throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
        }

        // 4.更新子订单状态
        detailService.updateRefundStatusById(apply.getOrderDetailId(), r.getStatus());

        // 5.异步发送退款请求
        if (agree) {
            sendRefundRequestAsync(apply);
        }

        // 6.站内通知（best-effort）：事务提交后通知学员审批结果
        if (agree) {
            notifyRefundNotice(
                    apply,
                    "退款申请已通过审批",
                    "你的退款申请已审批通过，正在处理原路退回");
        } else {
            notifyRefundNotice(
                    apply,
                    "退款申请未通过审批",
                    "你的退款申请未通过审批，请查看订单详情了解原因");
        }
    }

    @Override
    @Transactional
    public void cancelRefundApply(RefundCancelDTO cancelDTO) {
        // 1.查询退款申请记录（只允许撤销自己的申请；他人记录按不存在处理）
        Long applyId = cancelDTO.getId();
        Long detailId = cancelDTO.getOrderDetailId();
        List<RefundApply> list = lambdaQuery()
                .eq(applyId != null, RefundApply::getId, applyId)
                .eq(detailId != null, RefundApply::getOrderDetailId, detailId)
                .eq(RefundApply::getUserId, UserContext.getUser())
                .orderByDesc(RefundApply::getId)
                .list();
        // 2.判断是否为空
        if (CollUtils.isEmpty(list)) {
            return;
        }
        // 3.获取最新一次退款记录，判断状态
        RefundApply apply = list.get(0);
        if (!RefundStatus.UN_APPROVE.equalsValue(apply.getStatus())) {
            // 申请已经完成审批或退款，不能撤销
            throw new BizIllegalException(REFUND_APPROVED);
        }
        // 4.更新退款记录
        // ⚠️ 与老项目的一处有意差异（bug 修复）：老代码用的是入参 applyId / r.getOrderDetailId()，
        // 而按"订单明细id"取消时 applyId 为 null（updateById 会直接抛 id 不能为空）、
        // r 里也没设 orderDetailId。这里统一改成从查出来的记录取。
        RefundApply r = new RefundApply();
        r.setId(apply.getId());
        r.setStatus(RefundStatus.CANCEL.getValue());
        r.setMessage(RefundStatus.CANCEL.getProgressName());
        boolean success = updateById(r);
        if (!success) {
            throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
        }
        // 5.更新子订单状态
        detailService.updateRefundStatusById(apply.getOrderDetailId(), r.getStatus());
    }

    @Override
    public RefundApplyVO queryRefundDetailByDetailId(Long detailId) {
        // 1.查询申请记录
        List<RefundApply> refundApplies = queryByDetailId(detailId);
        if (CollUtils.isEmpty(refundApplies)) {
            return null;
        }

        // 2.获取最近一次记录，转换vo
        RefundApply apply = refundApplies.get(0);
        RefundApplyVO vo = BeanUtils.copyBean(apply, RefundApplyVO.class);

        // 3.查询订单信息
        Order order = orderMapper.getById(apply.getOrderId());
        if (order == null) {
            // 老代码在这里直接 order.getPayOrderNo() 会 NPE
            log.warn("退款单 {} 对应的订单 {} 不存在", apply.getId(), apply.getOrderId());
            return vo;
        }
        vo.setPayOrderNo(order.getPayOrderNo());
        vo.setOrderTime(order.getCreateTime());
        vo.setPaySuccessTime(order.getPayTime());

        vo.setPayChannel(PayChannel.desc(order.getPayChannel()));
        vo.setRefundChannel(RefundChannelEnum.desc(apply.getRefundChannel()));
        vo.setRefundOrderNo(apply.getRefundOrderNo());
        return vo;
    }

    @Override
    @Transactional
    public void handleRefundResult(RefundResultDTO result) {
        // 0.消息判空
        if (result == null || result.getBizRefundOrderId() == null) {
            log.error("收到非法的退款结果通知，忽略：{}", result);
            return;
        }
        // 1.查询退款申请记录
        RefundApply refundApply = getById(result.getBizRefundOrderId());
        if (refundApply == null) {
            log.warn("退款结果通知对应的退款单不存在，bizRefundOrderId={}", result.getBizRefundOrderId());
            return;
        }
        UserContext.setUser(refundApply.getApprover());
        // 2.判断结果，支付宝支付有可能直接返回退款成功结果，微信只会返回退款中
        RefundApply r = new RefundApply();
        r.setId(refundApply.getId());
        r.setRefundChannel(result.getRefundChannel());
        r.setRefundOrderNo(result.getRefundOrderNo());
        // 2.1.判断状态是否退款中
        int status = result.getStatus();
        if (status == RefundResultDTO.RUNNING) {
            // 退款中，结果未知，将其它数据写入数据库即可
            lambdaUpdate()
                    .set(RefundApply::getRefundChannel, r.getRefundChannel())
                    .set(RefundApply::getRefundOrderNo, r.getRefundOrderNo())
                    .eq(RefundApply::getId, refundApply.getId())
                    .eq(RefundApply::getStatus, RefundStatus.AGREE.getValue())
                    .update();
            return;
        }

        // 2.2.判断退款成功还是失败
        if (status == RefundResultDTO.SUCCESS) {
            // 退款成功，记录状态
            r.setStatus(RefundStatus.SUCCESS.getValue());
            r.setMessage(RefundStatus.SUCCESS.getProgressName());
        } else {
            // 2.3.退款失败，需要记录状态及退款失败原因
            r.setStatus(RefundStatus.FAILED.getValue());
            r.setMessage(RefundStatus.FAILED.getProgressName());
            r.setFailedReason(result.getMsg());
        }

        // 2.4.按状态机推进。重复消息和迟到消息不会把已完成退款改回中间态。
        r.setFinishTime(LocalDateTime.now());
        boolean transitioned;
        if (status == RefundResultDTO.SUCCESS) {
            transitioned = lambdaUpdate()
                    .set(RefundApply::getStatus, RefundStatus.SUCCESS.getValue())
                    .set(RefundApply::getMessage, RefundStatus.SUCCESS.getProgressName())
                    .set(RefundApply::getRefundChannel, r.getRefundChannel())
                    .set(RefundApply::getRefundOrderNo, r.getRefundOrderNo())
                    .set(RefundApply::getFinishTime, r.getFinishTime())
                    .eq(RefundApply::getId, refundApply.getId())
                    .in(RefundApply::getStatus, RefundStatus.AGREE.getValue(), RefundStatus.FAILED.getValue())
                    .update();
        } else {
            transitioned = lambdaUpdate()
                    .set(RefundApply::getStatus, RefundStatus.FAILED.getValue())
                    .set(RefundApply::getMessage, RefundStatus.FAILED.getProgressName())
                    .set(RefundApply::getFailedReason, r.getFailedReason())
                    .set(RefundApply::getRefundChannel, r.getRefundChannel())
                    .set(RefundApply::getRefundOrderNo, r.getRefundOrderNo())
                    .set(RefundApply::getFinishTime, r.getFinishTime())
                    .eq(RefundApply::getId, refundApply.getId())
                    .eq(RefundApply::getStatus, RefundStatus.AGREE.getValue())
                    .update();
        }
        if (!transitioned) {
            log.debug("退款结果消息重复或状态已终结，refundId={}, currentStatus={}, incomingStatus={}",
                    refundApply.getId(), refundApply.getStatus(), status);
            if (status == RefundResultDTO.SUCCESS
                    && RefundStatus.SUCCESS.equalsValue(refundApply.getStatus())) {
                // 退款状态已经落库，但上一次 order.refund 可能没投出去（outbox 事件未写入或 relay 未成功）。
                // 重复回调允许再 append 一条：outbox 每条事件有独立 eventId，重复投递由消费端
                // processed_event 去重 + 业务状态（uk_user_course / 课表删除幂等）兜底。
                sendRefundSuccessEvent(refundApply);
            }
            return;
        }

        // 3.更新子订单状态
        detailService.updateRefundStatusById(refundApply.getOrderDetailId(), r.getStatus());

        // 4.如果是退款成功，要取消用户报名的课程
        if (status == RefundResultDTO.SUCCESS) {
            // 4.1.查询子订单信息（避免 detail 为 null 时 NPE）
            OrderDetail detail = detailService.getById(refundApply.getOrderDetailId());
            if (detail == null) {
                log.error("退款成功但订单明细不存在，refundId={}, detailId={}",
                        refundApply.getId(), refundApply.getOrderDetailId());
                return;
            }
            // 4.2.写入 outbox 事件（事件类型 order.refund → order.topic / order.refund，
            //     由 tj-learning 消费退课），与上面的退款状态迁移同事务落库
            sendRefundSuccessEvent(refundApply);
            // 4.3.站内通知（best-effort）：事务提交后通知学员退款已到账
            notifyRefundNotice(
                    refundApply,
                    "退款已到账",
                    "你的订单退款已成功原路退回，点击查看详情");
        }
    }

    @Override
    public List<RefundApply> queryApplyToSend(int index, int size) {
        Page<RefundApply> page = lambdaQuery()
                .eq(RefundApply::getStatus, AGREE.getValue())
                .page(new Page<>(index, size));
        if (page == null || CollUtils.isEmpty(page.getRecords())) {
            return CollUtils.emptyList();
        }
        return page.getRecords();
    }

    @Override
    @Transactional
    public void sendRefundRequest(RefundApply refundApply) {
        // 1.组织请求参数（pay-domain 的 RefundApplyDTO 只有 @Builder，没有无参构造）
        RefundApplyDTO applyDTO = RefundApplyDTO.builder()
                .bizOrderNo(refundApply.getOrderId())
                .bizRefundOrderNo(refundApply.getId())
                .refundAmount(refundApply.getRefundAmount())
                .build();
        // 2.发送退款请求（客户端已降级：调用失败返回 null，这是正常路径而不是异常）
        RefundResultDTO result = payClient.applyRefund(applyDTO);
        if (result == null) {
            // 只告警，不丢状态：退款申请仍停留在"同意退款"，等接入/恢复后由定时任务补发
            log.warn("退款请求无有效结果（支付服务不可用或渠道未返回），refundId={}", refundApply.getId());
            return;
        }
        // 3.处理退款结果
        handleRefundResult(result);
    }

    @Override
    @Transactional
    public boolean checkRefundStatus(RefundApply refundApply) {
        // 1.先检查是否已经退款成功
        Integer status = refundApply.getStatus();
        if (!AGREE.equalsValue(status)) {
            return true;
        }
        // 2.远程查询，判断是否已经退款成功（客户端失败降级返回 null）
        RefundResultDTO result = payClient.queryRefundResult(refundApply.getId());
        if (result == null) {
            // 没有有效结果（支付服务不可用 / 退款数据不存在）：视为"未结束"，等下次定时任务再查
            return false;
        }
        // 3.处理退款结果
        handleRefundResult(result);
        return result.getStatus() != RefundResultDTO.RUNNING;
    }

    /** 用专用线程池异步发起退款（老项目为 ThreadPoolTaskExecutor，配置见 ThreadPoolConfig） */
    private void sendRefundRequestAsync(RefundApply refundApply) {
        sendRefundRequestExecutor.execute(() -> this.sendRefundRequest(refundApply));
    }

    /**
     * 退款审批/到账后向学员投递站内通知（best-effort）。
     * <p>事务提交后通过 {@code messageClient.createInboxNoticeAsync} 异步投递，
     * 任何异常仅记录 warn 日志，绝不影响退款主流程。</p>
     */
    private void notifyRefundNotice(RefundApply apply, String title, String content) {
        try {
            if (messageClient == null || apply == null) {
                return;
            }
            Long userId = apply.getUserId();
            Long orderId = apply.getOrderId();
            if (userId == null || userId <= 0 || orderId == null) {
                return;
            }
            runAfterCommit(() -> {
                try {
                    messageClient.createInboxNoticeAsync(
                            userId,
                            InboxNoticeType.SYSTEM,
                            title,
                            content,
                            orderId,
                            InboxJumpType.ORDER,
                            null);
                } catch (Exception e) {
                    log.warn("投递退款站内通知失败（不影响退款主流程）：refundId={}, orderId={}, userId={}, title={}",
                            apply.getId(), orderId, userId, title, e);
                }
            });
        } catch (Exception e) {
            log.warn("投递退款站内通知失败（不影响退款主流程）：refundId={}, title={}",
                    apply == null ? null : apply.getId(), title, e);
        }
    }

    private static void runAfterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    /**
     * 追加退款成功事件（outbox）：与 {@code handleRefundResult} 的退款状态迁移同事务落库，
     * 提交后由 tj-common 的 {@code OutboxRelay} 投递到 {@code order.topic / order.refund}
     * （tj-learning 的 {@code listenLessonRefund-in-0} 消费退课）。
     * <p>事件类型同时也是 routing key，必须与 {@code trade-service.yaml} 的
     * {@code tj.outbox.routes.order.refund} 以及 {@code orderRefund-out-0} 的
     * {@code routing-key-expression} 保持一致；payload 是 {@code OrderBasicDTO} 的 JSON
     * （orderId / userId / courseIds），与原来直发的消息体完全一致。</p>
     * <p>重复 append 是允许的：outbox 至少一次投递，消费端按 processed_event / 业务状态兜底。</p>
     */
    private void sendRefundSuccessEvent(RefundApply refundApply) {
        OrderDetail detail = detailService.getById(refundApply.getOrderDetailId());
        if (detail == null) {
            log.warn("退款成功但订单明细不存在，无法写入退课事件，refundId={}", refundApply.getId());
            return;
        }
        outboxWriter.append(
                TradeMqConstants.Event.AGGREGATE_ORDER,
                String.valueOf(refundApply.getOrderId()),
                MqConstants.Key.ORDER_REFUND_KEY,
                JSON.toJSONString(OrderBasicDTO.builder()
                        .orderId(refundApply.getOrderId())
                        .userId(refundApply.getUserId())
                        .courseIds(CollUtils.singletonList(detail.getCourseId()))
                        .build())
        );
        // 原逻辑：直接发 MQ，与退款状态落库不在同一事务，发送失败/进程崩溃会丢退课事件（H1）
        // mqHelper.send(
        //         MqConstants.Binding.ORDER_REFUND_OUT,
        //         OrderBasicDTO.builder()
        //                 .orderId(refundApply.getOrderId())
        //                 .userId(refundApply.getUserId())
        //                 .courseIds(CollUtils.singletonList(detail.getCourseId()))
        //                 .build());
    }
}
