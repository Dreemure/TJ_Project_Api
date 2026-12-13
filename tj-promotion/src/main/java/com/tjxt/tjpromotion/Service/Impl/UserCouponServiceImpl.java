package com.tjxt.tjpromotion.Service.Impl;

import com.alibaba.fastjson2.JSON;
import com.baomidou.mybatisplus.core.metadata.OrderItem;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Autoconfigure.Outbox.OutboxWriter;
import com.tjxt.tjcommon.Exceptions.BizIllegalException;
import com.tjxt.tjcommon.Exceptions.DbException;
import com.tjxt.tjcommon.Exceptions.UnauthorizedException;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjcommon.Utils.CollUtils;
import com.tjxt.tjcommon.Utils.NumberUtils;
import com.tjxt.tjcommon.Utils.UserContext;
import com.tjxt.tjpromotion.Constants.PromotionConstants;
import com.tjxt.tjpromotion.Constants.PromotionErrorInfo;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.ExchangeCode;
import com.tjxt.tjpromotion.Entity.UserCoupon;
import com.tjxt.tjpromotion.Enums.ExchangeCodeStatus;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import com.tjxt.tjpromotion.Mapper.CouponMapper;
import com.tjxt.tjpromotion.Mapper.UserCouponMapper;
import com.tjxt.tjpromotion.Model.Dto.DiscountRuleDTO;
import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Model.Query.UserCouponQuery;
import com.tjxt.tjpromotion.Model.Vo.CouponVO;
import com.tjxt.tjpromotion.Service.IExchangeCodeService;
import com.tjxt.tjpromotion.Service.IUserCouponService;
import com.tjxt.tjpromotion.Utils.CodeUtil;
import com.tjxt.tjpromotion.Utils.DiscountRuleCodec;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * <p>
 * 用户领取优惠券的记录，是真正使用的优惠券信息 服务实现类
 * </p>
 *
 * <p><b>领券链路（老项目同款）</b>：{@code receiveCoupon/exchangeCoupon} 先跑 Lua 脚本，
 * 把"活动时间、库存、每人限领"三件事放在 Redis 里原子校验，通过后<b>只发一条 MQ 消息</b>，
 * 真正的落库（扣库存 + 写 user_coupon + 回写兑换码状态）在消费端 {@link #checkAndCreateUserCoupon}。
 * 这样发券的写库压力被削峰，且 Lua 已经拦掉了超发。</p>
 *
 * <p><b>MQ 绑定</b>：投递只走 outbox。{@code receiveCoupon/exchangeCoupon} 把领券请求写成 outbox 事件
 * {@code coupon.receive}（payload 就是消费端 {@code Consumer<UserCouponDTO>} 要的那个 DTO 的 JSON），
 * 由 tj-common 的 relay 按 {@code tj.outbox.routes.coupon.receive=couponReceive-out-0} 投到
 * destination {@code promotion.topic}、routingKey {@code coupon.receive}
 * （见 {@code docker/nacos/promotion-service.yaml}）。业务代码不再直接调 {@code StreamMqHelper}。</p>
 *
 * <p><b>为什么不再直发</b>：直发是"先发消息、后落库"（或反过来），进程在两步之间退出就丢事件；
 * outbox 把"待发事件"和业务写入放进同一个本地事务，relay 至少投递一次。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserCouponServiceImpl extends ServiceImpl<UserCouponMapper, UserCoupon> implements IUserCouponService {

    private final CouponMapper couponMapper;

    private final IExchangeCodeService codeService;

    private final StringRedisTemplate redisTemplate;

    /**
     * outbox 写入端（tj-common 的 OutboxAutoConfiguration 自动装配）。
     * <p>领券/兑换请求只写这里、由 relay 投递。原来直发 MQ 用的 {@code StreamMqHelper} 依赖已经移除：
     * 本类拿不到 MQ 发送能力，就不会再有人绕过 outbox 直发。</p>
     */
    private final OutboxWriter outboxWriter;

    private static final RedisScript<Long> RECEIVE_COUPON_SCRIPT;
    private static final RedisScript<String> EXCHANGE_COUPON_SCRIPT;

    static {
        RECEIVE_COUPON_SCRIPT = RedisScript.of(new ClassPathResource("lua/receive_coupon.lua"), Long.class);
        EXCHANGE_COUPON_SCRIPT = RedisScript.of(new ClassPathResource("lua/exchange_coupon.lua"), String.class);
    }

    @Override
    public void receiveCoupon(Long couponId) {
        // 1.执行LUA脚本，判断结果
        // 1.1.准备参数：key1=券缓存（库存/时间），key2=用户领券次数
        String key1 = PromotionConstants.COUPON_CACHE_KEY_PREFIX + couponId;
        String key2 = PromotionConstants.USER_COUPON_CACHE_KEY_PREFIX + couponId;
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new UnauthorizedException(PromotionErrorInfo.Msg.USER_NOT_LOGIN);
        }
        // 1.2.执行脚本
        Long r = redisTemplate.execute(RECEIVE_COUPON_SCRIPT, List.of(key1, key2), userId.toString());
        int result = NumberUtils.null2Zero(r).intValue();
        if (result != 0) {
            // 结果大于0，说明出现异常
            throw new BizIllegalException(errorMsg(PromotionConstants.RECEIVE_COUPON_ERROR_MSG, result));
        }
        // 2.把"领券请求"写进 outbox，由 relay 投递；消费端 PromotionMqHandler.listenCouponReceive 负责落库。
        //    payload 必须是消费端反序列化的那个类型（Consumer<UserCouponDTO>）的 JSON，不要再包一层事件信封，
        //    否则消费端拿到的 DTO 字段全是 null。
        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(userId);
        uc.setCouponId(couponId);
        outboxWriter.append(
                PromotionConstants.OUTBOX_AGGREGATE_COUPON,
                userCouponAggregateId(userId, couponId),
                PromotionConstants.OUTBOX_EVENT_COUPON_RECEIVE,
                JSON.toJSONString(uc));
        // 原：mqHelper.send(MqConstants.Binding.COUPON_RECEIVE_OUT, uc);
    }

    @Transactional
    @Override
    public void checkAndCreateUserCoupon(UserCouponDTO uc) {
        // 1.查询优惠券
        Coupon coupon = couponMapper.selectById(uc.getCouponId());
        if (coupon == null) {
            throw new BizIllegalException(PromotionErrorInfo.Msg.COUPON_NOT_EXISTS);
        }
        // 2.新增一个用户券（先 INSERT 再自增，唯一键是重复投递的最终防线）
        //    原：先 int r = couponMapper.incrIssueNum(coupon.getId()) 再 saveUserCoupon(...)；
        //    重复投递时 INSERT 抛 DuplicateKeyException，若先自增，异常被捕获后自增仍会随事务提交，库存被多扣一次。
        boolean created = saveUserCoupon(coupon, uc.getUserId());
        // 3.更新优惠券的已经发放的数量 + 1（带 issue_num < total_num 条件，防超发）
        //    只有真正插入了用户券才自增；重复投递视为"已发放"，不再自增。
        if (created) {
            int r = couponMapper.incrIssueNum(coupon.getId());
            if (r == 0) {
                // 抛错回滚，刚插入的用户券一并撤销，避免"库存不足但券已发"
                throw new BizIllegalException(PromotionErrorInfo.Msg.COUPON_STOCK_NOT_ENOUGH);
            }
        } else {
            log.info("用户券已存在，判定为重复投递/已发放，跳过发放数量自增：userId={}, couponId={}",
                    uc.getUserId(), uc.getCouponId());
        }
        // 原：UserCoupon userCoupon = saveUserCoupon(coupon, uc.getUserId());
        //     返回值原本只给第 5 步已下线的 promotion.coupon.issued 事件取 aggregateId，
        //     事件删掉后没有调用方需要主键（save(uc) 仍会回填 uc.getId()）。

        // 4.更新兑换码状态（兑换码领取才有 serialNum）
        //    重复投递也要执行：兑换码在 Lua 里已置位，消费端要保证状态最终一致（UPDATE 幂等）。
        if (uc.getSerialNum() != null) {
            codeService.lambdaUpdate()
                    .set(ExchangeCode::getUserId, uc.getUserId())
                    .set(ExchangeCode::getStatus, ExchangeCodeStatus.USED)
                    .eq(ExchangeCode::getId, uc.getSerialNum())
                    .update();
        }

        // 5.原"发券成功事件（promotion.coupon.issued）"已下线：
        //    全仓没有该事件的消费者、promotion-service.yaml 里也没有 tj.outbox.routes 路由，
        //    继续 append 只会在 relay 里重试 6 次后进死信。发券链路对外只有 coupon.receive 一条事件。
        // 原：outboxWriter.append(PromotionConstants.OUTBOX_AGGREGATE_COUPON,
        //            String.valueOf(userCoupon.getId()), PromotionConstants.OUTBOX_EVENT_COUPON_ISSUED,
        //            JSON.toJSONString(OutboxPayloads.of("userId", uc.getUserId(), ...)));
    }

    @Override
    public void exchangeCoupon(String code) {
        // 1.校验并解析兑换码（顺带取出序列号，Base32 + 校验码双重验证）
        long serialNum = CodeUtil.parseCode(code);
        // 2.执行LUA脚本：位图判重 + ZSet 反查券id + 券缓存校验时间与限领
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new UnauthorizedException(PromotionErrorInfo.Msg.USER_NOT_LOGIN);
        }
        String result = redisTemplate.execute(
                EXCHANGE_COUPON_SCRIPT,
                List.of(PromotionConstants.COUPON_CODE_MAP_KEY, PromotionConstants.COUPON_RANGE_KEY),
                String.valueOf(serialNum), String.valueOf(serialNum + 5000), userId.toString());
        long r = NumberUtils.parseLong(result);
        if (r < 10) {
            // 异常结果应该是在1~5之间
            throw new BizIllegalException(errorMsg(PromotionConstants.EXCHANGE_COUPON_ERROR_MSG, (int) r));
        }
        // 3.把"兑换请求"写进 outbox（与手动领取同一条事件、同一个消费者），由 relay 投递。
        //    couponId 取 Lua 脚本反查出来的券模板 id，serialNum 让消费端回写兑换码状态。
        UserCouponDTO uc = new UserCouponDTO();
        uc.setUserId(userId);
        uc.setCouponId(r);
        uc.setSerialNum((int) serialNum);
        outboxWriter.append(
                PromotionConstants.OUTBOX_AGGREGATE_COUPON,
                userCouponAggregateId(userId, r),
                PromotionConstants.OUTBOX_EVENT_COUPON_RECEIVE,
                JSON.toJSONString(uc));
        // 原：mqHelper.send(MqConstants.Binding.COUPON_RECEIVE_OUT, uc);
    }

    @Override
    public PageDTO<CouponVO> queryMyCouponPage(UserCouponQuery query) {
        // 1.获取当前用户
        Long userId = UserContext.getUser();
        // 2.分页查询用户券（按有效期结束时间倒序）
        Page<UserCoupon> page = lambdaQuery()
                .eq(UserCoupon::getUserId, userId)
                .eq(UserCoupon::getStatus, query.getStatus())
                // MyBatis-Plus 3.5.17 的 OrderItem 没有 (column, asc) 构造函数，用静态工厂
                .page(query.toMpPage(OrderItem.asc("term_end_time")));
        List<UserCoupon> records = page.getRecords();
        if (CollUtils.isEmpty(records)) {
            return PageDTO.empty(page);
        }

        // 3.获取优惠券详细信息（用户券 → 券模板）
        Set<Long> couponIds = records.stream().map(UserCoupon::getCouponId).collect(Collectors.toSet());
        List<Coupon> coupons = couponMapper.selectBatchIds(couponIds);
        // 4.封装VO
        return PageDTO.of(page, BeanUtils.copyList(coupons, CouponVO.class));
    }

    @Override
    @Transactional
    public void writeOffCoupon(List<Long> userCouponIds) {
        // 0.空集合直接返回：MyBatis-Plus 的 listByIds 遇到空集合会拼出非法的 `IN ()`
        if (CollUtils.isEmpty(userCouponIds)) {
            return;
        }
        Long userId = UserContext.getUser();
        if (userId == null) {
            throw new UnauthorizedException(PromotionErrorInfo.Msg.USER_NOT_LOGIN);
        }
        List<Long> distinctIds = userCouponIds.stream().filter(Objects::nonNull).distinct().collect(Collectors.toList());
        if (distinctIds.isEmpty()) {
            return;
        }
        // 1.查询用户券并校验归属。订单与核销必须保持全量成功或全量回滚。
        List<UserCoupon> userCoupons = listByIds(distinctIds);
        if (userCoupons.size() != distinctIds.size()
                || userCoupons.stream().anyMatch(c -> c == null || !Objects.equals(c.getUserId(), userId))) {
            throw new BizIllegalException(PromotionErrorInfo.Msg.COUPON_WRITE_OFF_FAILED);
        }
        // 2.校验状态和有效期。真正的写入仍由下面的条件 UPDATE 再检查一次，防止并发抢券。
        LocalDateTime now = LocalDateTime.now();
        if (userCoupons.stream()
                .anyMatch(c -> UserCouponStatus.UNUSED != c.getStatus()
                        || c.getTermBeginTime() == null || c.getTermEndTime() == null
                        || now.isBefore(c.getTermBeginTime()) || now.isAfter(c.getTermEndTime()))) {
            throw new BizIllegalException(PromotionErrorInfo.Msg.COUPON_WRITE_OFF_FAILED);
        }
        // 3.逐张原子核销，任何一张失败都会让本地事务和外层 Seata 分支一起回滚。
        for (UserCoupon coupon : userCoupons) {
            int updated = baseMapper.markUsedIfValid(
                    coupon.getId(), userId, now,
                    UserCouponStatus.UNUSED.getValue(),
                    UserCouponStatus.USED.getValue(), now);
            if (updated != 1) {
                throw new BizIllegalException(PromotionErrorInfo.Msg.COUPON_WRITE_OFF_FAILED);
            }
        }
        // 4.按模板统计本次实际核销数量，避免同一模板多张用户券只增加 1。
        Map<Long, Long> counts = userCoupons.stream()
                .collect(Collectors.groupingBy(UserCoupon::getCouponId, Collectors.counting()));
        counts.forEach((couponId, count) -> {
            if (couponMapper.incrUsedNum(couponId, Math.toIntExact(count)) != 1) {
                throw new DbException(PromotionErrorInfo.Msg.UPDATE_USED_NUM_FAILED);
            }
        });

        // 5.原"核销成功事件（promotion.coupon.used）"已下线：没有消费者、没有 tj.outbox.routes 路由，
        //    追加出去只会在 relay 里重试到死信。核销结果通过返回/异常告知调用方（tj-trade），不再发事件。
        // 原：for (UserCoupon coupon : userCoupons) {
        //         outboxWriter.append(PromotionConstants.OUTBOX_AGGREGATE_COUPON,
        //                 String.valueOf(coupon.getId()), PromotionConstants.OUTBOX_EVENT_COUPON_USED,
        //                 JSON.toJSONString(OutboxPayloads.of("userId", userId, "couponId", coupon.getCouponId(), ...)));
        //     }
    }

    @Override
    @Transactional
    public void refundCoupon(List<Long> userCouponIds) {
        // 0.空集合直接返回（同 writeOffCoupon）
        if (CollUtils.isEmpty(userCouponIds)) {
            return;
        }
        // 1.查询用户券
        List<UserCoupon> userCoupons = listByIds(userCouponIds);
        if (CollUtils.isEmpty(userCoupons)) {
            return;
        }
        // 2.只退还"已使用"的券：未过期→未使用，已过期→已过期
        LocalDateTime now = LocalDateTime.now();
        List<UserCoupon> valid = userCoupons.stream()
                .filter(c -> c != null && UserCouponStatus.USED == c.getStatus())
                .collect(Collectors.toList());
        if (CollUtils.isEmpty(valid)) {
            return;
        }
        // 3.判断有效期，决定退回后的状态
        List<UserCoupon> updates = valid.stream()
                .map(c -> new UserCoupon()
                        .setId(c.getId())
                        .setStatus(c.getTermEndTime() != null && now.isAfter(c.getTermEndTime())
                                ? UserCouponStatus.EXPIRED : UserCouponStatus.UNUSED))
                .collect(Collectors.toList());
        boolean success = updateBatchById(updates);
        if (!success) {
            return;
        }
        // 4.回减券模板的已使用数量
        incrUsedNum(valid, -1);
    }

    @Override
    public List<String> queryDiscountRules(List<Long> userCouponIds) {
        // 1.查询优惠券信息（老项目这里取的是"已使用"的券：订单详情要展示"这一单用了哪些优惠"）
        if (CollUtils.isEmpty(userCouponIds)) {
            return CollUtils.emptyList();
        }
        List<Coupon> coupons = baseMapper.queryCouponByUserCouponIds(userCouponIds, UserCouponStatus.USED);
        if (CollUtils.isEmpty(coupons)) {
            return CollUtils.emptyList();
        }
        // 2.转换规则（渲染逻辑统一收口在 DiscountRuleCodec，避免规则文案出现第二个版本）
        return DiscountRuleCodec.renderAll(coupons.stream()
                .map(DiscountRuleDTO::from)
                .collect(Collectors.toList()));
    }

    /* ==================== 内部方法 ==================== */

    /**
     * 保存用户券，返回是否真正插入了一条新记录。
     * <p>{@code user_coupon} 上有唯一键 {@code uk_user_coupon_user_coupon(user_id, coupon_id)}：
     * 同一用户对同一券模板只会有一条记录。outbox 是 at-least-once，重复投递走到这里时 INSERT 会
     * 命中唯一键，捕获 {@link DuplicateKeyException} 并返回 {@code false}，由调用方按"已发放"处理，
     * 不再自增 {@code coupon.issue_num}。</p>
     * <p>原签名是 void（返回值只给已下线的 promotion.coupon.issued 事件取 aggregateId）；
     * 现在返回 boolean 用来区分"新插入"和"命中唯一键"。</p>
     */
    private boolean saveUserCoupon(Coupon coupon, Long userId) {
        // 1.基本信息
        UserCoupon uc = new UserCoupon();
        uc.setUserId(userId);
        uc.setCouponId(coupon.getId());
        // 2.有效期信息：指定了 termDays 就按"领取时刻 + N 天"，否则用券模板上的固定起止时间
        LocalDateTime termBeginTime = coupon.getTermBeginTime();
        LocalDateTime termEndTime = coupon.getTermEndTime();
        if (termBeginTime == null) {
            termBeginTime = LocalDateTime.now();
            termEndTime = termBeginTime.plusDays(NumberUtils.null2Zero(coupon.getTermDays()));
        }
        uc.setTermBeginTime(termBeginTime);
        uc.setTermEndTime(termEndTime);
        // 3.保存（insert 后 uc.getId() 有值，需要时仍可从实体取）
        try {
            save(uc);
        } catch (DuplicateKeyException e) {
            // 唯一键兜底：同一用户重复领取/relay 重复投递。不抛异常，交给调用方按"已发放"处理。
            log.info("命中 user_coupon 唯一键，判定为重复投递/已发放：userId={}, couponId={}",
                    userId, coupon.getId());
            return false;
        }
        // 原：return uc;（签名 private UserCoupon saveUserCoupon(...)，事件下线后改回 void）
        return true;
    }

    /**
     * 领券/兑换事件的 aggregateId。
     * <p>用户券要到消费端才 INSERT，此刻还没有 {@code user_coupon.id}，用「用户 + 券模板」这对业务主键
     * （{@code userId:couponId}）代表"这张还没落库的用户券"：同一用户同一模板的请求落在同一个聚合上，
     * relay 单轮按 id 升序发布，不会互相插队。</p>
     */
    private String userCouponAggregateId(Long userId, Long couponId) {
        return userId + ":" + couponId;
    }

    /** 批量增减券模板的已使用数量；失败说明券模板被并发删改，直接抛错回滚事务 */
    private void incrUsedNum(List<UserCoupon> userCoupons, int amount) {
        Map<Long, Long> counts = userCoupons.stream()
                .map(UserCoupon::getCouponId)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(id -> id, Collectors.counting()));
        counts.forEach((couponId, count) -> {
            int delta = Math.multiplyExact(Math.toIntExact(count), amount);
            if (couponMapper.incrUsedNum(couponId, delta) != 1) {
                throw new DbException(PromotionErrorInfo.Msg.UPDATE_USED_NUM_FAILED);
            }
        });
    }

    /**
     * Lua 脚本返回的错误码转文案。
     * <p>老项目直接 {@code array[r - 1]}：脚本返回了预期外的值时（例如脚本被改过）会抛
     * {@code ArrayIndexOutOfBoundsException}，这里做一次边界兜底。</p>
     */
    private String errorMsg(String[] messages, int code) {
        if (code <= 0 || code > messages.length) {
            log.error("Lua 脚本返回了预期外的结果码：{}", code);
            return "优惠券操作失败";
        }
        return messages[code - 1];
    }
}
