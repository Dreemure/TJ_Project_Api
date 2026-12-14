package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.TypeReference;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.paydomain.Constants.PayChannel;
import com.tjxt.paydomain.Constants.RefundChannelEnum;
import com.tjxt.tjcommon.Cache.RedisCacheHelper;
import com.tjxt.tjcommon.Constants.ErrorInfo;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Cache.RoleCache;
import com.tjxt.tjmicroservice.Client.UserGrpcClient;
import com.tjxt.tjmicroservice.Model.Dto.Course.CoursePurchaseInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.IdAndNumDTO;
import com.tjxt.tjmicroservice.Model.Dto.User.UserDTO;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Entity.RefundApply;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Enums.RefundStatus;
import com.tjxt.tjtrade.Constants.TradeCacheKeys;
import com.tjxt.tjtrade.Mapper.OrderDetailMapper;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Mapper.RefundApplyMapper;
import com.tjxt.tjtrade.Model.Query.OrderDetailPageQuery;
import com.tjxt.tjtrade.Model.Dto.EnrollmentCountDTO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailAdminVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailPageVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailStatsVO;
import com.tjxt.tjtrade.Model.Vo.OrderProgressNodeVO;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_NOT_EXISTS;
import static com.tjxt.tjtrade.Enums.OrderStatus.ENROLLED;
import static com.tjxt.tjtrade.Enums.OrderStatus.FINISHED;
import static com.tjxt.tjtrade.Enums.OrderStatus.NO_PAY;
import static com.tjxt.tjtrade.Enums.OrderStatus.PAYED;
import static com.tjxt.tjtrade.Enums.OrderStatus.REFUNDED;

/**
 * 订单明细查询与更新，为交易 gRPC 接口提供业务数据。
 * <p>用户展示信息查询允许降级，不影响订单事实数据。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderDetailServiceImpl extends ServiceImpl<OrderDetailMapper, OrderDetail> implements IOrderDetailService {

    private static final Duration ENROLLMENT_TTL = Duration.ofMinutes(1);
    private static final Duration PURCHASE_INFO_TTL = Duration.ofMinutes(1);

    private final UserGrpcClient userClient;

    private final OrderMapper orderMapper;

    private final RefundApplyMapper applyMapper;

    private final RoleCache roleCache;

    private final RedisCacheHelper cacheHelper;

    @Override
    @Transactional
    public void updateStatusByOrderId(Long orderId, Integer status) {
        List<OrderDetail> details = queryByOrderId(orderId);
        boolean success = lambdaUpdate()
                .set(OrderDetail::getStatus, status)
                .eq(OrderDetail::getOrderId, orderId)
                .update();
        if (!success) {
            throw new DbException(ErrorInfo.Msg.DB_UPDATE_EXCEPTION);
        }
        evictEnrollmentCaches(details);
    }

    @Override
    public List<OrderDetail> queryByOrderIds(List<Long> orderIds) {
        if (CollUtils.isEmpty(orderIds)) {
            return CollUtils.emptyList();
        }
        return lambdaQuery().in(OrderDetail::getOrderId, orderIds).list();
    }

    @Override
    public List<OrderDetail> queryByOrderId(Long orderId) {
        return lambdaQuery().eq(OrderDetail::getOrderId, orderId).list();
    }

    @Override
    public OrderDetailStatsVO queryOrderStats() {
        OrderDetailStatsVO vo = baseMapper.selectOrderStats();
        if (vo == null) {
            vo = new OrderDetailStatsVO();
        }
        long count = vo.getTotalCount() == null ? 0L : vo.getTotalCount();
        long unpaid = vo.getUnpaidAmount() == null ? 0L : vo.getUnpaidAmount();
        long closed = vo.getClosedAmount() == null ? 0L : vo.getClosedAmount();
        long refunded = vo.getRefundedAmount() == null ? 0L : vo.getRefundedAmount();
        long paid = vo.getPaidAmount() == null ? 0L : vo.getPaidAmount();
        vo.setTotalCount(count);
        vo.setUnpaidAmount(unpaid);
        vo.setClosedAmount(closed);
        vo.setRefundedAmount(refunded);
        vo.setPaidAmount(paid);
        vo.setTotalAmount(unpaid + closed + refunded + paid);
        return vo;
    }

    @Override
    public PageDTO<OrderDetailPageVO> queryDetailForPage(OrderDetailPageQuery query) {
        // 1.分页和排序条件
        Page<OrderDetail> p = query.toMpPageDefaultSortByCreateTimeDesc();
        // 2.可能有用户条件（手机号 → 用户id，gRPC 失败返回 null，这里等同于"查不到"）
        Long userId = null;
        if (StringUtils.isNotBlank(query.getMobile())) {
            userId = userClient.exchangeUserIdWithPhone(query.getMobile());
            if (userId == null) {
                // 学生不存在，则返回空数据
                return PageDTO.empty(0L, 0L);
            }
        }
        // 3.搜索
        Page<OrderDetail> page = lambdaQuery()
                .eq(query.getId() != null, OrderDetail::getId, query.getId())
                .eq(query.getStatus() != null, OrderDetail::getStatus, query.getStatus())
                .eq(query.getRefundStatus() != null, OrderDetail::getRefundStatus, query.getRefundStatus())
                .eq(StringUtils.isNotBlank(query.getPayChannel()), OrderDetail::getPayChannel, query.getPayChannel())
                .ge(query.getOrderStartTime() != null, OrderDetail::getCreateTime, query.getOrderStartTime())
                .le(query.getOrderEndTime() != null, OrderDetail::getCreateTime, query.getOrderEndTime())
                .eq(userId != null, OrderDetail::getUserId, userId)
                .page(p);
        // 4.判断是否为空
        List<OrderDetail> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }
        // 5.查询订单中的用户信息（只读链路：远程失败只告警，不把"用户服务抖动"变成 400）
        Set<Long> uIds = records.stream().map(OrderDetail::getUserId).collect(Collectors.toSet());
        List<UserDTO> users = userClient.queryUserByIds(uIds);
        Map<Long, UserDTO> userMap = CollUtils.isEmpty(users)
                ? new HashMap<>()
                : users.stream().collect(Collectors.toMap(UserDTO::getId, u -> u, (a, b) -> a));
        if (userMap.isEmpty()) {
            log.warn("分页查询订单明细时未能取到用户信息，userIds={}", uIds);
        }

        // 6.数据转换
        List<OrderDetailPageVO> list = new ArrayList<>(records.size());
        for (OrderDetail record : records) {
            // 6.1.转换vo
            OrderDetailPageVO v = BeanUtils.toBean(record, OrderDetailPageVO.class);
            list.add(v);
            // 6.2.用户信息（查不到时 name 显示 "--"，手机号留空）
            UserDTO u = userMap.get(record.getUserId());
            v.setName(roleCache.exchangeRoleName(u));
            v.setMobile(u == null ? null : u.getCellPhone());
            // 6.3.其它
            v.setPayChannel(PayChannel.desc(record.getPayChannel()));
            v.setStatusDesc(OrderStatus.desc(record.getStatus()));
            v.setRefundStatusDesc(RefundStatus.desc(record.getRefundStatus()));
        }

        return PageDTO.of(page, list);
    }

    @Override
    public OrderDetailAdminVO queryOrdersDetailProgress(Long id) {
        // 1.查询订单明细
        OrderDetail detail = getById(id);
        if (detail == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        // 2.查询对应订单（自定义 SQL，不走逻辑删除过滤）
        Order order = orderMapper.getById(detail.getOrderId());
        if (order == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        // 3.查询退款申请单
        List<RefundApply> refundApplyList = null;
        RefundApply refundApply = null;
        if (detail.getRefundStatus() != null && detail.getRefundStatus() != 0) {
            refundApplyList = applyMapper.queryByDetailId(detail.getId());
            if (CollUtils.isNotEmpty(refundApplyList)) {
                refundApply = refundApplyList.get(0);
            }
        }

        // 4.查询学生和申请人信息
        Set<Long> uIds = new HashSet<>(2);
        uIds.add(detail.getUserId());
        if (refundApply != null && refundApply.getCreater() != null) {
            uIds.add(refundApply.getCreater());
        }
        List<UserDTO> userDTOS = userClient.queryUserByIds(uIds);
        Map<Long, UserDTO> userMap = CollUtils.isEmpty(userDTOS)
                ? new HashMap<>()
                : userDTOS.stream().collect(Collectors.toMap(UserDTO::getId, u -> u, (a, b) -> a));
        if (userMap.isEmpty()) {
            log.warn("查询订单明细进度时未能取到用户信息，userIds={}", uIds);
        }

        // 5.数据处理
        OrderDetailAdminVO vo = BeanUtils.toBean(detail, OrderDetailAdminVO.class);
        vo.setMessage(order.getMessage());
        vo.setPayChannel(PayChannel.desc(order.getPayChannel()));
        // 5.1.订单流水信息
        vo.setPayOrderNo(order.getPayOrderNo());
        if (refundApply != null) {
            vo.setRefundOrderNo(refundApply.getRefundOrderNo());
            vo.setRefundChannel(RefundChannelEnum.desc(refundApply.getRefundChannel()));
            vo.setFailedReason(refundApply.getFailedReason());
        }
        // 5.2.学员信息（查不到时留空而不是 NPE）
        UserDTO student = userMap.get(detail.getUserId());
        if (student != null) {
            vo.setStudentName(student.getName());
            vo.setMobile(student.getCellPhone());
        }

        // 5.3.退款单信息
        if (refundApply != null) {
            vo.setRefundApplyId(refundApply.getId());
            UserDTO proposer = userMap.get(refundApply.getCreater());
            if (proposer != null) {
                vo.setRefundProposerName(proposer.getName());
            }
            vo.setRefundReason(refundApply.getRefundReason());
            vo.setRemark(refundApply.getRemark());
            vo.setRefundMessage(refundApply.getMessage());
        }

        // 5.4.课程有效期
        Integer validDuration = detail.getValidDuration();
        if (order.getPayTime() != null && validDuration != null && validDuration > 0) {
            // 已经支付成功，设置课程有效期（validDuration 单位是"月"，与老项目此处一致）
            vo.setStudyValidTime(order.getPayTime().plusMonths(validDuration));
        }

        // 5.5.设置订单进度
        List<OrderProgressNodeVO> progressNodes = packageProgressNodes(order, refundApply);
        vo.setNodes(progressNodes);

        // 5.6.是否允许退款:
        // - 已经支付并且当前没有退款
        // - 当前只且只有1次退款并且退款进程已完结
        vo.setCanRefund(
                (OrderStatus.canRefund(detail.getStatus()) && refundApply == null) ||
                        (refundApply != null && refundApplyList.size() == 1 &&
                                !RefundStatus.inProgress(refundApply.getStatus()))
        );
        return vo;
    }

    @Override
    public List<OrderProgressNodeVO> packageProgressNodes(Order order, RefundApply refundApply) {
        // 1.先填充订单交易的每个节点的时间值
        List<OrderProgressNodeVO> list = new ArrayList<>();
        // 1.1.下单时间
        list.add(new OrderProgressNodeVO(NO_PAY.getProgressName(), order.getCreateTime()));
        // 1.2.支付成功时间
        list.add(new OrderProgressNodeVO(PAYED.getProgressName(), order.getPayTime()));
        // 1.3.交易关闭时间
        list.add(new OrderProgressNodeVO(OrderStatus.CLOSED.getProgressName(), order.getCloseTime()));
        // 1.4.交易完成时间
        list.add(new OrderProgressNodeVO(FINISHED.getProgressName(), order.getFinishTime()));
        if (refundApply == null) {
            // 1.5.没有退款参数情况下，默认是用户端查询，添加退款成功时间字段
            list.add(new OrderProgressNodeVO(OrderStatus.REFUNDED.getProgressName(), order.getRefundTime()));
        } else {
            // 2.再填充订单退款的每个节点的时间值
            // 2.1.订单申请退款
            list.add(new OrderProgressNodeVO(RefundStatus.UN_APPROVE.getProgressName(), refundApply.getCreateTime()));
            // 2.2.订单审批时间（审批成功或失败）
            list.add(new OrderProgressNodeVO(RefundStatus.AGREE.getProgressName(), refundApply.getApproveTime()));
            // 2.3.退款结束时间（学员取消、退款成功、退款关闭）
            RefundStatus status = RefundStatus.of(refundApply.getStatus());
            if (status != null) {
                list.add(new OrderProgressNodeVO(status.getProgressName(), refundApply.getFinishTime()));
            }
        }

        // 3.然后过滤掉没有时间的节点，再按照时间进行排序，升序
        return list.stream()
                .filter(nodeVO -> nodeVO.getTime() != null)
                .sorted(Comparator.comparing(OrderProgressNodeVO::getTime))
                .collect(Collectors.toList());
    }

    @Override
    public void markDetailSuccessByOrderId(Long id, String payChannel, LocalDateTime successTime) {
        List<OrderDetail> details = queryByOrderId(id);
        if (CollUtils.isEmpty(details)) {
            return;
        }
        for (OrderDetail detail : details) {
            detail.setStatus(PAYED.getValue());
            detail.setPayChannel(payChannel);
            // ⚠️ 与老项目的一处有意差异（bug 修复）：
            // 老代码这里写的是 successTime.plusMinutes(validDuration)，而 validDuration 的单位是"月"
            // （同一类的 queryOrdersDetailProgress 用的就是 plusMonths），照抄会让课程 12 分钟后过期。
            // 另外 validDuration 允许为空（schema 注释："空则代表永久有效"），老写法会直接 NPE。
            Integer validDuration = detail.getValidDuration();
            if (validDuration != null && validDuration > 0) {
                detail.setCourseExpireTime(successTime.plusMonths(validDuration));
            }
        }
        updateBatchById(details);
        evictEnrollmentCaches(details);
    }

    @Override
    public void updateRefundStatusById(Long orderDetailId, int status) {
        OrderDetail detail = getById(orderDetailId);
        var update = lambdaUpdate()
                .set(OrderDetail::getRefundStatus, status)
                .eq(OrderDetail::getId, orderDetailId);
        if (RefundStatus.SUCCESS.getValue() == status) {
            update.in(OrderDetail::getRefundStatus,
                    RefundStatus.AGREE.getValue(), RefundStatus.FAILED.getValue());
        } else {
            update.eq(OrderDetail::getRefundStatus, RefundStatus.AGREE.getValue());
        }
        boolean changed = update.update();
        if (changed && detail != null) {
            evictEnrollmentCaches(List.of(detail));
        }
    }

    @Override
    public List<Long> queryCourseIdsByOrderId(Long orderId) {
        return baseMapper.queryCourseIdsByOrderId(orderId);
    }

    @Override
    public Boolean checkCourseOrderInfo(Long courseId) {
        // 1.获取用户（gRPC 服务端由 UserRelayServerInterceptor 从 metadata 透传到 UserContext）
        Long userId = UserContext.getUser();
        if (userId == null) {
            // 没有登录信息（例如直连调用未透传 user-info），按"未购买"处理，避免退化成全表查询
            log.warn("判断课程是否购买时未取到登录用户，courseId={}", courseId);
            return false;
        }

        // 2.查询订单明细
        List<OrderDetail> orders = lambdaQuery()
                .eq(OrderDetail::getUserId, userId)
                .eq(OrderDetail::getCourseId, courseId)
                .in(OrderDetail::getStatus, PAYED.getValue(), FINISHED.getValue(), ENROLLED.getValue())
                .list();

        // 3.判断是否存在订单
        if (CollUtils.isEmpty(orders)) {
            return false;
        }

        // 4.找到未过期的（courseExpireTime 为空表示永久有效，老代码这里会 NPE）
        LocalDateTime now = LocalDateTime.now();
        return orders.stream().anyMatch(o ->
                o.getCourseExpireTime() == null || o.getCourseExpireTime().isAfter(now));
    }

    @Override
    public Map<Long, Integer> countEnrollNumOfCourse(List<Long> courseIdList) {
        // 0.gRPC 的 repeated 字段可能是空列表：直接短路，避免拼出 `IN ()` 这种非法 SQL
        if (CollUtils.isEmpty(courseIdList)) {
            return CollUtils.emptyMap();
        }
        List<EnrollmentCountDTO> counts = cacheHelper.getOrLoadBatch(
                courseIdList,
                TradeCacheKeys::enrollmentCount,
                new TypeReference<EnrollmentCountDTO>() {
                },
                ENROLLMENT_TTL,
                Duration.ZERO,
                missingIds -> loadEnrollmentCounts(missingIds),
                EnrollmentCountDTO::courseId);
        return counts.stream().collect(Collectors.toMap(
                EnrollmentCountDTO::courseId,
                EnrollmentCountDTO::count,
                (left, right) -> left));
    }

    @Override
    public Map<Long, Integer> countEnrollCourseOfStudent(List<Long> studentIds) {
        // 0.gRPC 的 repeated 字段可能是空列表：直接短路，避免拼出 `IN ()` 这种非法 SQL
        if (CollUtils.isEmpty(studentIds)) {
            return CollUtils.emptyMap();
        }
        // 1.条件构造
        QueryWrapper<OrderDetail> wrapper = new QueryWrapper<>();
        wrapper.lambda()
                .in(OrderDetail::getUserId, studentIds)
                .in(OrderDetail::getStatus, PAYED.getValue(), FINISHED.getValue(), ENROLLED.getValue());
        // 2.统计
        List<IdAndNumDTO> list = baseMapper.countEnrollCourseOfStudent(wrapper);

        // 3.转换返回
        return IdAndNumDTO.toMap(list);
    }

    @Override
    public CoursePurchaseInfoDTO getPurchaseInfoOfCourse(Long courseId) {
        return cacheHelper.getOrLoad(
                TradeCacheKeys.coursePurchase(courseId),
                new TypeReference<CoursePurchaseInfoDTO>() {
                },
                PURCHASE_INFO_TTL,
                PURCHASE_INFO_TTL,
                () -> loadPurchaseInfo(courseId));
    }

    private CoursePurchaseInfoDTO loadPurchaseInfo(Long courseId) {
        // 1.统计报名人数（已支付/已完成/已报名）
        Integer enrollNum = Math.toIntExact(lambdaQuery()
                .eq(OrderDetail::getCourseId, courseId)
                .in(OrderDetail::getStatus, PAYED.getValue(), FINISHED.getValue(), ENROLLED.getValue())
                .count());
        // 2.统计退款人数
        Integer refundNum = Math.toIntExact(lambdaQuery()
                .eq(OrderDetail::getCourseId, courseId)
                .eq(OrderDetail::getStatus, REFUNDED.getValue())
                .count());
        // 3.统计销售额（该课程一条明细都没有时 SUM 返回 NULL，兜底为 0）
        Integer realPayAmount = baseMapper.countRealPayAmountByCourseId(courseId);

        return new CoursePurchaseInfoDTO(enrollNum, refundNum, realPayAmount == null ? 0 : realPayAmount);
    }

    private List<EnrollmentCountDTO> loadEnrollmentCounts(List<Long> courseIds) {
        QueryWrapper<OrderDetail> wrapper = new QueryWrapper<>();
        wrapper.lambda()
                .in(OrderDetail::getCourseId, courseIds)
                .in(OrderDetail::getStatus, PAYED.getValue(), FINISHED.getValue(), ENROLLED.getValue());
        Map<Long, Integer> countMap = IdAndNumDTO.toMap(baseMapper.countEnrollNumOfCourse(wrapper));
        return courseIds.stream()
                .map(courseId -> new EnrollmentCountDTO(courseId, countMap.getOrDefault(courseId, 0)))
                .toList();
    }

    private void evictEnrollmentCaches(List<OrderDetail> details) {
        cacheHelper.evictAllAfterCommit(details.stream()
                .map(OrderDetail::getCourseId)
                .distinct()
                .flatMap(courseId -> java.util.stream.Stream.of(
                        TradeCacheKeys.enrollmentCount(courseId),
                        TradeCacheKeys.coursePurchase(courseId)))
                .toList());
    }
}
