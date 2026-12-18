package com.tjxt.tjtrade.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.toolkit.IdWorker;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.messageapi.Client.MessageGrpcClient;
import com.tjxt.paydomain.Model.Dto.PayResultDTO;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BadRequestException;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjmicroservice.Client.CourseGrpcClient;
import com.tjxt.tjmicroservice.Client.PromotionGrpcClient;
import com.tjxt.tjmicroservice.Constants.CourseStatus;
import com.tjxt.tjmicroservice.Constants.InboxJumpType;
import com.tjxt.tjmicroservice.Constants.InboxNoticeType;
import com.tjxt.tjmicroservice.Model.Dto.Course.CourseSimpleInfoDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;
import com.tjxt.tjmicroservice.Model.Dto.Trade.OrderBasicDTO;
import com.tjxt.tjtrade.Config.TradeProperties;
import com.tjxt.tjtrade.Constants.TradeMqConstants;
import com.tjxt.tjtrade.Utils.OwnerGuard;
import com.tjxt.tjtrade.Entity.Order;
import com.tjxt.tjtrade.Entity.OrderDetail;
import com.tjxt.tjtrade.Enums.OrderCancelReason;
import com.tjxt.tjtrade.Enums.OrderStatus;
import com.tjxt.tjtrade.Enums.RefundStatus;
import com.tjxt.tjtrade.Mapper.OrderMapper;
import com.tjxt.tjtrade.Model.Dto.PlaceOrderDTO;
import com.tjxt.tjtrade.Model.Query.OrderPageQuery;
import com.tjxt.tjtrade.Model.Vo.OrderConfirmVO;
import com.tjxt.tjtrade.Model.Vo.OrderCourseVO;
import com.tjxt.tjtrade.Model.Vo.OrderDetailVO;
import com.tjxt.tjtrade.Model.Vo.OrderPageVO;
import com.tjxt.tjtrade.Model.Vo.OrderVO;
import com.tjxt.tjtrade.Model.Vo.PlaceOrderResultVO;
import com.tjxt.tjtrade.Service.ICartService;
import com.tjxt.tjtrade.Service.IOrderDetailService;
import com.tjxt.tjtrade.Service.IOrderService;
import lombok.extern.slf4j.Slf4j;
import org.apache.seata.spring.annotation.GlobalTransactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.tjxt.tjcommon.Constants.ErrorInfo.Msg.OPERATE_FAILED;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.COURSE_EXPIRED;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.COURSE_NOT_EXISTS;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.COURSE_NOT_FOR_SALE;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.COURSE_NOT_FREE;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_ALREADY_FINISH;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.ORDER_NOT_EXISTS;
import static com.tjxt.tjtrade.Constants.TradeErrorInfo.PLACE_ORDER_FAILED;

/**
 * 校验课程及优惠后创建订单，通过 MQ 推进后续业务。
 * <p>优惠写操作失败须中止；没有优惠券时跳过优惠调用。
 */
@Slf4j
@Service
public class OrderServiceImpl extends ServiceImpl<OrderMapper, Order> implements IOrderService {

    private final CourseGrpcClient courseClient;
    private final IOrderDetailService detailService;
    private final ICartService cartService;
    private final TradeProperties tradeProperties;
    private final PromotionGrpcClient promotionClient;
    /** outbox 写入端：订单支付/关闭/超时事件与订单状态更新同事务落库（本服务不再直接发 MQ） */
    private final OutboxWriter outboxWriter;
    /** 站内通知 gRPC 客户端（message-api 自动装配；兼容测试构造器可为空） */
    private final MessageGrpcClient messageClient;

    @Autowired
    public OrderServiceImpl(
            CourseGrpcClient courseClient,
            IOrderDetailService detailService,
            ICartService cartService,
            TradeProperties tradeProperties,
            PromotionGrpcClient promotionClient,
            OutboxWriter outboxWriter,
            @Autowired(required = false) MessageGrpcClient messageClient) {
        this.courseClient = courseClient;
        this.detailService = detailService;
        this.cartService = cartService;
        this.tradeProperties = tradeProperties;
        this.promotionClient = promotionClient;
        this.outboxWriter = outboxWriter;
        this.messageClient = messageClient;
    }

    /** 兼容旧 6 参构造调用（如仅测 outbox / 并发关单的单元测试） */
    public OrderServiceImpl(
            CourseGrpcClient courseClient,
            IOrderDetailService detailService,
            ICartService cartService,
            TradeProperties tradeProperties,
            PromotionGrpcClient promotionClient,
            OutboxWriter outboxWriter) {
        this(courseClient, detailService, cartService, tradeProperties, promotionClient, outboxWriter, null);
    }

    @Override
    @GlobalTransactional(timeoutMills = 60000, rollbackFor = Exception.class)
    @Transactional
    public PlaceOrderResultVO placeOrder(PlaceOrderDTO placeOrderDTO) {
        Long userId = UserContext.getUser();
        String requestId = normalizeRequestId(placeOrderDTO.getRequestId());
        // 0.幂等：同一个请求号（或同一个预下单 orderId）的重试——双击、网络超时后重发、刷新后重提——
        //   直接返回已落库的那张订单，不再重复写订单 / 删购物车 / 核销优惠券
        PlaceOrderResultVO replayed = findReplayOrder(placeOrderDTO.getOrderId(), userId, requestId);
        if (replayed != null) {
            return replayed;
        }
        // 1.查询课程费用信息，如果不可购买，这里直接报错
        List<CourseSimpleInfoDTO> courseInfos = getOnShelfCourse(placeOrderDTO.getCourseIds());
        // 2.封装订单信息
        Order order = new Order();
        // 2.1.计算订单金额
        Integer totalAmount = courseInfos.stream()
                .map(c -> c.getPrice() == null ? 0 : c.getPrice())
                .reduce(Integer::sum).orElse(0);
        // 2.2.计算优惠金额
        order.setDiscountAmount(0);
        List<Long> couponIds = placeOrderDTO.getCouponIds();
        CouponDiscountDTO discount = null;
        List<OrderCourseDTO> orderCourses = toOrderCourses(courseInfos);
        if (CollUtils.isNotEmpty(couponIds)) {
            // 促销 SDK 的新签名需要 (券id, 券规则, 课程列表) 三个参数：
            // 规则串先由 queryDiscountRules 取回，课程必须走 courses 字段（不要拼进 rules）
            List<String> rules = promotionClient.queryDiscountRules(couponIds);
            discount = promotionClient.queryDiscountDetailByOrder(couponIds, rules, orderCourses);
            if (discount != null) {
                order.setDiscountAmount(discount.getDiscountAmount() == null ? 0 : discount.getDiscountAmount());
                // 新客户端不回填 ids，取不到时沿用用户提交的券id，避免 coupon_ids 落成空数组
                order.setCouponIds(CollUtils.isNotEmpty(discount.getIds()) ? discount.getIds() : couponIds);
            }
        }
        Integer realAmount = totalAmount - order.getDiscountAmount();
        // 2.3.封装其它信息
        order.setUserId(userId);
        order.setTotalAmount(totalAmount);
        order.setRealAmount(realAmount);
        order.setStatus(OrderStatus.NO_PAY.getValue());
        order.setMessage(OrderStatus.NO_PAY.getProgressName());
        // 2.4.订单id（预下单接口已经生成，这里直接沿用）
        Long orderId = placeOrderDTO.getOrderId();
        order.setId(orderId);
        // 2.5.下单请求号（客户端幂等键，可空）
        order.setRequestId(requestId);

        // 3.封装订单详情
        List<OrderDetail> orderDetails = new ArrayList<>(courseInfos.size());
        for (CourseSimpleInfoDTO courseInfo : courseInfos) {
            Integer discountValue = discount == null ? 0 : discountValueOf(discount, courseInfo.getId());
            orderDetails.add(packageOrderDetail(courseInfo, order, discountValue));
        }

        // 4.写入数据库
        try {
            saveOrderAndDetails(order, orderDetails);
        } catch (DuplicateKeyException e) {
            // 并发重试：两个请求同时通过了第 0 步的前置检查，另一个先落了库。
            // 以数据库唯一键为准，当前读回先到的那张订单并当作成功返回；读不到说明冲突另有原因，原样抛出。
            PlaceOrderResultVO winner = findReplayOrderAfterConflict(orderId, userId, requestId);
            if (winner != null) {
                return winner;
            }
            throw e;
        }

        // 5.删除购物车数据
        cartService.deleteCartByUserAndCourseIds(userId, placeOrderDTO.getCourseIds());

        // 6.核销优惠券（无券不发请求：新客户端失败会抛异常，空请求没有意义）
        if (CollUtils.isNotEmpty(couponIds)) {
            promotionClient.writeOffCoupon(couponIds);
        }

        // 7.构建下单结果
        return buildPlaceOrderResult(order);
    }

    /** 下单请求号归一化：去首尾空白，空串视为未传（null 才能落库为 SQL NULL，不占唯一索引） */
    private String normalizeRequestId(String requestId) {
        if (requestId == null) {
            return null;
        }
        String trimmed = requestId.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * 幂等回放（快路径）：按请求号查（含逻辑删除的原单），查不到再按预下单 orderId 查。
     * <p>orderId 由 {@code prePlaceOrder} 生成、下单时原样回传，所以同一张结算页的重试即使
     * 是旧客户端（不传 requestId）也落在同一张订单上。</p>
     *
     * @return 已存在订单对应的下单结果；不存在返回 null
     */
    private PlaceOrderResultVO findReplayOrder(Long orderId, Long userId, String requestId) {
        Order existing = null;
        if (requestId != null) {
            existing = baseMapper.selectByRequestId(userId, requestId);
        }
        if (existing == null && orderId != null) {
            existing = baseMapper.getById(orderId);
        }
        return toReplayResult(existing, userId, requestId);
    }

    /**
     * 并发撞唯一键后的回放：用当前读（FOR UPDATE）取最新已提交的那张订单，
     * 避免可重复读快照看不到并发事务刚提交的行。
     */
    private PlaceOrderResultVO findReplayOrderAfterConflict(Long orderId, Long userId, String requestId) {
        Order existing = null;
        if (requestId != null) {
            existing = baseMapper.selectByRequestIdForUpdate(userId, requestId);
        }
        if (existing == null && orderId != null) {
            existing = baseMapper.selectByIdForUpdate(orderId);
        }
        return toReplayResult(existing, userId, requestId);
    }

    /** 已有订单 → 下单结果；订单属于别人时按「订单不存在」处理，不暴露他人订单的存在性 */
    private PlaceOrderResultVO toReplayResult(Order existing, Long userId, String requestId) {
        if (existing == null) {
            return null;
        }
        if (!Objects.equals(existing.getUserId(), userId)) {
            throw new BizIllegalException(ORDER_NOT_EXISTS);
        }
        log.info("[下单幂等] 命中已存在订单，直接返回原单: orderId={}, requestId={}", existing.getId(), requestId);
        return buildPlaceOrderResult(existing);
    }

    /**
     * 订单 → 下单结果。超时时间 = 创建时间 + 支付 TTL（与 {@code queryOrderStatus} 的口径一致）；
     * 首次下单时实体上的 createTime 还是空的，回落到「现在 + TTL」，与改动前返回值相同。
     */
    private PlaceOrderResultVO buildPlaceOrderResult(Order order) {
        LocalDateTime baseTime = order.getCreateTime() == null ? LocalDateTime.now() : order.getCreateTime();
        return PlaceOrderResultVO.builder()
                .orderId(order.getId())
                .payAmount(order.getRealAmount())
                .status(order.getStatus())
                .payOutTime(baseTime.plusMinutes(tradeProperties.getPayOrderTTLMinutes()))
                .build();
    }

    /**
     * 查询课程并校验可售状态。
     * <p>与老项目的一处差异：<b>显式判空</b>。gRPC 客户端在课程服务不可用时降级返回空集合，
     * 老代码会继续走下去并落一张 0 元订单，这里改成直接报"课程不存在"。</p>
     */
    private List<CourseSimpleInfoDTO> getOnShelfCourse(List<Long> courseIds) {
        // 1.查询课程
        List<CourseSimpleInfoDTO> courseInfos = courseClient.getSimpleInfoList(courseIds);
        if (CollUtils.isEmpty(courseInfos)) {
            log.warn("课程信息为空（课程服务不可用或课程不存在），courseIds={}", courseIds);
            throw new BizIllegalException(COURSE_NOT_EXISTS);
        }
        LocalDateTime now = LocalDateTime.now();
        // 2.判断状态
        for (CourseSimpleInfoDTO courseInfo : courseInfos) {
            // 2.1.检查课程是否上架
            if (!CourseStatus.SHELF.equalsValue(courseInfo.getStatus())) {
                throw new BizIllegalException(COURSE_NOT_FOR_SALE);
            }
            // 2.2.检查课程是否过期（购买截止时间允许为空 = 不限购期）
            if (courseInfo.getPurchaseEndTime() != null && courseInfo.getPurchaseEndTime().isBefore(now)) {
                throw new BizIllegalException(COURSE_EXPIRED);
            }
        }
        return courseInfos;
    }

    /** 课程简要信息 → 促销服务需要的课程 DTO（cateId 取三级分类id，price 单位分） */
    private List<OrderCourseDTO> toOrderCourses(List<CourseSimpleInfoDTO> courseInfos) {
        return courseInfos.stream()
                .map(c -> new OrderCourseDTO()
                        .setId(c.getId())
                        .setCateId(c.getThirdCateId())
                        .setPrice(c.getPrice() == null ? 0 : c.getPrice()))
                .collect(Collectors.toList());
    }

    /** 取某课程在本单中的优惠金额；明细缺失或值为 null 时按 0 处理 */
    private Integer discountValueOf(CouponDiscountDTO discount, Long courseId) {
        Map<Long, Integer> detail = discount.getDiscountDetail();
        if (detail == null) {
            return 0;
        }
        Integer value = detail.get(courseId);
        return value == null ? 0 : value;
    }

    @Override
    @Transactional
    public PlaceOrderResultVO enrolledFreeCourse(Long courseId) {
        Long userId = UserContext.getUser();
        // 1.查询课程信息
        List<Long> cIds = CollUtils.singletonList(courseId);
        List<CourseSimpleInfoDTO> courseInfos = getOnShelfCourse(cIds);
        if (CollUtils.isEmpty(courseInfos)) {
            // 课程不存在
            throw new BizIllegalException(COURSE_NOT_EXISTS);
        }
        CourseSimpleInfoDTO courseInfo = courseInfos.get(0);
        if (courseInfo.getFree() == null || !courseInfo.getFree()) {
            // 非免费课程，直接报错
            throw new BizIllegalException(COURSE_NOT_FREE);
        }
        // 2.创建订单
        Order order = new Order();
        // 2.1.基本信息
        order.setUserId(userId);
        order.setTotalAmount(0);
        order.setDiscountAmount(0);
        order.setRealAmount(0);
        order.setStatus(OrderStatus.ENROLLED.getValue());
        order.setFinishTime(LocalDateTime.now());
        order.setMessage(OrderStatus.ENROLLED.getProgressName());
        // 2.2.订单id
        Long orderId = IdWorker.getId(order);
        order.setId(orderId);

        // 3.订单详情
        OrderDetail detail = packageOrderDetail(courseInfo, order, 0);

        // 4.写入数据库
        saveOrderAndDetails(order, CollUtils.singletonList(detail));

        // 5.【outbox】报名成功事件与订单落库同事务写入，提交后由 tj-common 的 OutboxRelay 异步投递；
        //    事件类型 order.pay → 绑定 orderPay-out-0（order.topic / order.pay，见 trade-service.yaml），
        //    与原来直接发 MQ 的交换机和 routing key 完全一致，下游消费端无需改动
        outboxWriter.append(
                TradeMqConstants.Event.AGGREGATE_ORDER,
                String.valueOf(orderId),
                TradeMqConstants.Event.ORDER_PAY,
                JSON.toJSONString(OrderBasicDTO.builder()
                        .orderId(orderId)
                        .userId(userId)
                        .courseIds(cIds)
                        .finishTime(order.getFinishTime())
                        .build())
        );
        // 原逻辑：直接发 MQ，与订单落库不在同一事务，提交后进程崩溃会丢消息
        // mqHelper.send(
        //         MqConstants.Binding.ORDER_PAY_OUT,
        //         OrderBasicDTO.builder()
        //                 .orderId(orderId)
        //                 .userId(userId)
        //                 .courseIds(cIds)
        //                 .finishTime(order.getFinishTime())
        //                 .build()
        // );
        // 6.返回vo
        return PlaceOrderResultVO.builder()
                .orderId(orderId)
                .payAmount(0)
                .status(order.getStatus())
                .build();
    }

    @Override
    public OrderConfirmVO prePlaceOrder(List<Long> courseIds) {
        // 1.查询课程信息（gRPC 失败返回空集合）
        List<CourseSimpleInfoDTO> courseInfos = courseClient.getSimpleInfoList(courseIds);
        if (CollUtils.isEmpty(courseInfos)) {
            throw new BizIllegalException(COURSE_NOT_EXISTS);
        }
        List<OrderCourseVO> courses = BeanUtils.copyList(courseInfos, OrderCourseVO.class);
        // 2.计算总价
        int total = courseInfos.stream()
                .mapToInt(c -> c.getPrice() == null ? 0 : c.getPrice())
                .sum();
        // 3.计算折扣：预下单阶段还没有选定券，券id与规则串都传空集合，
        //    促销服务按 courses 字段计算"这个订单最多能优惠多少"
        List<OrderCourseDTO> orderCourses = toOrderCourses(courseInfos);
        List<CouponDiscountDTO> discountSolution = promotionClient.findDiscountSolution(
                CollUtils.<Long>emptyList(), CollUtils.<String>emptyList(), orderCourses);
        // 4.生成订单id
        long orderId = IdWorker.getId();
        // 5.组织返回
        OrderConfirmVO vo = new OrderConfirmVO();
        vo.setOrderId(orderId);
        vo.setTotalAmount(total);
        vo.setDiscounts(discountSolution);
        vo.setCourses(courses);
        return vo;
    }

    /** 课程简要信息 + 订单 → 订单明细 */
    private OrderDetail packageOrderDetail(CourseSimpleInfoDTO courseInfo, Order order, Integer discountValue) {
        OrderDetail detail = new OrderDetail();
        detail.setUserId(order.getUserId());
        detail.setOrderId(order.getId());
        detail.setStatus(order.getStatus());
        detail.setCourseId(courseInfo.getId());
        detail.setPrice(courseInfo.getPrice());
        detail.setCoverUrl(courseInfo.getCoverUrl());
        detail.setName(courseInfo.getName());
        detail.setValidDuration(courseInfo.getValidDuration());
        int price = courseInfo.getPrice() == null ? 0 : courseInfo.getPrice();
        detail.setDiscountAmount(discountValue);
        detail.setRealPayAmount(price - discountValue);
        return detail;
    }

    @Override
    @Transactional
    public void saveOrderAndDetails(Order order, List<OrderDetail> orderDetails) {
        // 4.1.写订单
        boolean success = save(order);
        if (!success) {
            throw new DbException(PLACE_ORDER_FAILED);
        }
        // 4.2.写订单详情
        if (orderDetails.size() == 1) {
            success = detailService.save(orderDetails.get(0));
        } else {
            success = detailService.saveBatch(orderDetails);
        }
        if (!success) {
            throw new DbException(PLACE_ORDER_FAILED);
        }
    }

    @Override
    @Transactional
    public void cancelOrder(Long orderId, OrderCancelReason cancelReason) {
        Long userId = UserContext.getUser();
        // 1.查询订单
        Order order = getById(orderId);
        // 归属校验：只对用户主动取消校验归属。超时取消由延迟队列在 MQ 消费线程触发，
        // 该线程没有登录态（UserContext 为空），按用户归属校验会被误判成"他人订单"，
        // 导致超时订单永远关不掉、也发不出 trade.order.timeout 事件。
        if (order == null
                || (OrderCancelReason.USER_CANCEL == cancelReason && !Objects.equals(userId, order.getUserId()))) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        // 原逻辑（超时取消在 MQ 线程 UserContext 为空时会被拒绝）：
        // if (order == null || !Objects.equals(userId, order.getUserId())) {
        //     throw new BadRequestException(ORDER_NOT_EXISTS);
        // }
        // 2.判断订单状态是否已经取消，幂等判断
        if (OrderStatus.CLOSED.equalsValue(order.getStatus())) {
            // 订单已经取消，无需重复操作
            return;
        }
        // 3.判断订单是否未支付，只有未支付订单才可以取消
        if (!OrderStatus.NO_PAY.equalsValue(order.getStatus())) {
            throw new BizIllegalException(ORDER_ALREADY_FINISH);
        }
        // 4.可以更新订单状态为取消了（带上原状态条件，并发下只有一个能成功）
        //    同一时间戳同时用于 close_time 与 outbox payload，避免两处取 now() 出现毫秒级偏差
        LocalDateTime closeTime = LocalDateTime.now();
        boolean success = lambdaUpdate()
                .set(Order::getStatus, OrderStatus.CLOSED.getValue())
                .set(Order::getMessage, cancelReason.getMsg())
                .set(Order::getCloseTime, closeTime)
                // 原逻辑：.set(Order::getCloseTime, LocalDateTime.now())
                .eq(Order::getStatus, OrderStatus.NO_PAY.getValue())
                .eq(Order::getId, orderId)
                .update();
        if (!success) {
            return;
        }
        // 5.更新订单条目的状态
        detailService.updateStatusByOrderId(orderId, OrderStatus.CLOSED.getValue());

        // 6.【outbox】订单关闭/超时事件与上面的状态更新同事务落库：
        //    事务回滚则事件一起回滚，提交后由 tj-common 的 OutboxRelay 异步投递到 MQ
        //    （routing key = eventType）。事件类型区分：用户取消/后台关闭 → trade.order.closed；
        //    延迟查单档位耗尽 → trade.order.timeout。
        String eventType = OrderCancelReason.TIME_OUT == cancelReason
                ? TradeMqConstants.Event.ORDER_TIMEOUT
                : TradeMqConstants.Event.ORDER_CLOSED;
        outboxWriter.append(
                TradeMqConstants.Event.AGGREGATE_ORDER,
                String.valueOf(orderId),
                eventType,
                JSON.toJSONString(Map.of(
                        "orderId", orderId,
                        "bizOrderNo", String.valueOf(orderId),
                        "userId", order.getUserId(),
                        "finalAmount", order.getRealAmount() == null ? 0 : order.getRealAmount(),
                        "totalAmount", order.getTotalAmount() == null ? 0 : order.getTotalAmount(),
                        "discountAmount", order.getDiscountAmount() == null ? 0 : order.getDiscountAmount(),
                        "cancelReason", cancelReason.name(),
                        "closeTime", closeTime.toString()
                ))
        );

        // 7.退还优惠券（无券不发请求）
        if (CollUtils.isNotEmpty(order.getCouponIds())) {
            promotionClient.refundCoupon(order.getCouponIds());
        }
    }

    @Override
    public void deleteOrder(Long id) {
        // 1.获取登录用户
        Long userId = UserContext.getUser();
        // 2.查询订单
        Order order = getById(id);
        if (order == null) {
            return;
        }
        // 3.判断订单所属用户与当前登录用户是否一致
        if (!Objects.equals(order.getUserId(), userId)) {
            // 不一致，说明不是当前用户的订单，结束
            throw new BadRequestException("不能删除他人订单");
        }
        // 4.删除订单（@TableLogic，逻辑删除）
        boolean success = removeById(id);
        if (!success) {
            throw new DbException(OPERATE_FAILED);
        }
    }

    @Override
    public PageDTO<OrderPageVO> queryMyOrderPage(OrderPageQuery pageQuery) {
        Long userId = UserContext.getUser();
        // 1.分页排序条件
        Page<Order> p = pageQuery.toMpPageDefaultSortByCreateTimeDesc();
        // 2.分页查询订单
        Integer status = pageQuery.getStatus();
        Page<Order> page = lambdaQuery()
                .eq(status != null, Order::getStatus, status)
                .eq(Order::getUserId, userId)
                .page(p);
        // 3.数据判断
        List<Order> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(p);
        }
        // 4.查询订单明细信息
        List<Long> orderIds = records.stream().map(Order::getId).collect(Collectors.toList());
        // 4.1.根据订单id查询订单明细
        List<OrderDetail> details = detailService.queryByOrderIds(orderIds);
        // 4.2.将订单明细分组，key是订单id，值是订单下的所有detail
        Map<Long, List<OrderDetailVO>> detailMap = details.stream()
                .map(od -> BeanUtils.copyBean(od, OrderDetailVO.class))
                .collect(Collectors.groupingBy(OrderDetailVO::getOrderId));
        // 5.转换VO
        List<OrderPageVO> list = new ArrayList<>(orderIds.size());
        for (Order record : records) {
            // 5.1.转换订单
            OrderPageVO v = BeanUtils.toBean(record, OrderPageVO.class);
            list.add(v);
            // 5.2.写入vo
            v.setDetails(detailMap.get(record.getId()));
            v.setStatusDesc(OrderStatus.desc(v.getStatus()));
        }
        return PageDTO.of(page, list);
    }

    @Override
    public OrderVO queryOrderById(Long id) {
        // 1.查询订单
        Order order = getById(id);
        if (order == null) {
            throw new BadRequestException(ORDER_NOT_EXISTS);
        }
        // 2.查询订单详情
        OwnerGuard.requireOwner(order.getUserId(), ORDER_NOT_EXISTS);
        List<OrderDetail> details = detailService.queryByOrderId(id);
        // 3.转换VO
        // 3.1.订单
        OrderVO vo = BeanUtils.toBean(order, OrderVO.class);
        // 3.2.订单详情
        List<OrderDetailVO> dvs = BeanUtils.copyList(details, OrderDetailVO.class, (d, v) -> v.setCanRefund(
                // 订单已经支付，且 退款没有在进行中，标记为可退款状态
                OrderStatus.canRefund(d.getStatus()) && !RefundStatus.inProgress(v.getRefundStatus())
        ));
        vo.setDetails(dvs);
        // 3.3.订单进度
        vo.setProgressNodes(detailService.packageProgressNodes(order, null));

        // 3.4.优惠明细（无券不发请求，避免空请求打到促销服务）
        if (CollUtils.isNotEmpty(order.getCouponIds())) {
            List<String> rules = promotionClient.queryDiscountRules(order.getCouponIds());
            if (CollUtils.isNotEmpty(rules)) {
                vo.setCouponDesc(String.join("/", rules));
            }
        }
        return vo;
    }

    @Override
    public PlaceOrderResultVO queryOrderStatus(Long orderId) {
        // 1.查询订单
        Order order = getById(orderId);
        if (order == null) {
            throw new BizIllegalException(ORDER_NOT_EXISTS);
        }
        OwnerGuard.requireOwner(order.getUserId(), ORDER_NOT_EXISTS);
        // 2.计算超时时间
        LocalDateTime outTime = null;
        if (OrderStatus.NO_PAY.equalsValue(order.getStatus()) && order.getCreateTime() != null) {
            outTime = order.getCreateTime().plusMinutes(tradeProperties.getPayOrderTTLMinutes());
        }
        // 3.封装结果
        return PlaceOrderResultVO.builder()
                .orderId(orderId)
                .payAmount(order.getRealAmount())
                .status(order.getStatus())
                .payOutTime(outTime)
                .build();
    }

    @Override
    @Transactional
    public void handlePaySuccess(PayResultDTO payResult) {
        // 0.消息体判空（MQ 反序列化失败/脏消息时不要抛异常，直接忽略）
        if (payResult == null || payResult.getBizOrderId() == null) {
            log.error("收到非法的支付成功通知，忽略：{}", payResult);
            return;
        }
        // 1.查询订单
        Order order = getById(payResult.getBizOrderId());
        if (order == null) {
            log.warn("支付成功通知对应的订单不存在，orderId={}", payResult.getBizOrderId());
            return;
        }
        // 2.更新订单状态
        Order o = new Order();
        o.setId(order.getId());
        o.setStatus(OrderStatus.PAYED.getValue());
        o.setPayTime(payResult.getSuccessTime() == null ? LocalDateTime.now() : payResult.getSuccessTime());
        o.setPayChannel(payResult.getPayChannel());
        o.setPayOrderNo(payResult.getPayOrderNo());
        o.setMessage("用户支付成功");
        boolean transitioned = lambdaUpdate()
                .set(Order::getStatus, OrderStatus.PAYED.getValue())
                .set(Order::getPayTime, o.getPayTime())
                .set(Order::getPayChannel, o.getPayChannel())
                .set(Order::getPayOrderNo, o.getPayOrderNo())
                .set(Order::getMessage, o.getMessage())
                .eq(Order::getId, order.getId())
                .eq(Order::getStatus, OrderStatus.NO_PAY.getValue())
                .update();
        if (!transitioned) {
            if (OrderStatus.PAYED.equalsValue(order.getStatus())) {
                // 重复回调：首次成功时已经发过 order.pay；这里不再重发，避免同一订单重复投递。
                // 若担心首次投递丢失，用对账/补偿工具补发，而不是依赖回调重复触发。
                log.info("支付成功消息重复消费，订单已是已支付状态，忽略重发，orderId={}", order.getId());
            } else if (OrderStatus.CLOSED.equalsValue(order.getStatus())) {
                // 订单已关闭但收到支付成功：钱已到账，落一条补偿事件供人工/补偿流程处理
                log.error("已关闭订单收到支付成功，记录补偿事件，orderId={}, payOrderNo={}",
                        order.getId(), payResult.getPayOrderNo());
                outboxWriter.append(TradeMqConstants.Event.AGGREGATE_ORDER, String.valueOf(order.getId()),
                        TradeMqConstants.Event.PAY_AFTER_CLOSE,
                        JSON.toJSONString(Map.of(
                                "orderId", order.getId(),
                                "payOrderNo", payResult.getPayOrderNo() == null ? "" : payResult.getPayOrderNo(),
                                "payChannel", payResult.getPayChannel() == null ? "" : payResult.getPayChannel())));
            } else {
                log.warn("忽略不允许的支付状态迁移，orderId={}, currentStatus={}", order.getId(), order.getStatus());
            }
            return;
        }
        // 3.更新订单条目
        detailService.markDetailSuccessByOrderId(o.getId(), payResult.getPayChannel(), o.getPayTime());
        // 4.查询订单包含的课程信息
        List<Long> cIds = detailService.queryCourseIdsByOrderId(o.getId());
        // 5.【outbox】订单支付事件与上面的状态更新同事务落库（tj-learning 的 listenLessonPay-in-0
        //    与 tj-search 的 listenOrderPay 正在等这条 order.pay），不再直接发 MQ
        sendPaySuccessEvent(order, cIds, o.getPayTime());
        // 6.站内通知（best-effort）：事务提交后异步通知下单学员课程购买成功
        notifyPaySuccess(order);
    }

    /**
     * 支付成功后通知下单学员（best-effort）。
     * <p>事务提交后通过 {@code messageClient.createInboxNoticeAsync} 异步投递，
     * 任何异常仅记录 warn 日志，绝不影响支付回调主流程。</p>
     */
    private void notifyPaySuccess(Order order) {
        try {
            if (messageClient == null || order == null) {
                return;
            }
            Long userId = order.getUserId();
            Long orderId = order.getId();
            if (userId == null || userId <= 0 || orderId == null) {
                return;
            }
            runAfterCommit(() -> {
                try {
                    messageClient.createInboxNoticeAsync(
                            userId,
                            InboxNoticeType.SYSTEM,
                            "课程购买成功",
                            "你购买的课程已开通，点击查看订单详情",
                            orderId,
                            InboxJumpType.ORDER,
                            null);
                } catch (Exception e) {
                    log.warn("投递支付成功站内通知失败（不影响支付回调主流程）：orderId={}, userId={}",
                            orderId, userId, e);
                }
            });
        } catch (Exception e) {
            log.warn("投递支付成功站内通知失败（不影响支付回调主流程）：orderId={}",
                    order == null ? null : order.getId(), e);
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
     * 追加订单支付事件（outbox）：与 {@code handlePaySuccess} 的订单/明细状态更新同事务落库，
     * 提交后由 OutboxRelay 投递到 order.topic / order.pay。重复投递由下游按订单号幂等处理。
     */
    private void sendPaySuccessEvent(Order order, List<Long> courseIds, LocalDateTime payTime) {
        outboxWriter.append(
                TradeMqConstants.Event.AGGREGATE_ORDER,
                String.valueOf(order.getId()),
                TradeMqConstants.Event.ORDER_PAY,
                JSON.toJSONString(OrderBasicDTO.builder()
                        .orderId(order.getId())
                        .userId(order.getUserId())
                        .courseIds(courseIds)
                        .finishTime(payTime)
                        .build())
        );
        // 原逻辑：直接发 MQ，与订单状态更新不在同一事务，提交后进程崩溃会丢消息
        // mqHelper.send(
        //         MqConstants.Binding.ORDER_PAY_OUT,
        //         OrderBasicDTO.builder()
        //                 .orderId(order.getId())
        //                 .userId(order.getUserId())
        //                 .courseIds(courseIds)
        //                 .finishTime(payTime)
        //                 .build()
        // );
    }
}
