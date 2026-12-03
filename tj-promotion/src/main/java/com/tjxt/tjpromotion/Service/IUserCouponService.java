package com.tjxt.tjpromotion.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjpromotion.Entity.UserCoupon;
import com.tjxt.tjpromotion.Model.Dto.UserCouponDTO;
import com.tjxt.tjpromotion.Model.Query.UserCouponQuery;
import com.tjxt.tjpromotion.Model.Vo.CouponVO;

import java.util.List;

/**
 * <p>
 * 用户领取优惠券的记录，是真正使用的优惠券信息 服务类
 * </p>
 * <p>同时是 gRPC {@code PromotionService} 的业务出口之一：{@code WriteOffCoupon}、{@code RefundCoupon}、
 * {@code QueryDiscountRules} 分别落在 {@link #writeOffCoupon}、{@link #refundCoupon}、
 * {@link #queryDiscountRules}。</p>
 */
public interface IUserCouponService extends IService<UserCoupon> {

    /**
     * 领取优惠券：先跑 Lua 脚本做"活动时间 + 库存 + 每人限领"的原子校验，再发 MQ 通知落库。
     *
     * @param couponId 优惠券id
     */
    void receiveCoupon(Long couponId);

    /**
     * 落库：校验库存后写 user_coupon，并回写兑换码状态。由 MQ 消费端调用。
     *
     * @param uc 领券消息（userId + couponId + serialNum）
     */
    void checkAndCreateUserCoupon(UserCouponDTO uc);

    /**
     * 兑换码兑换优惠券：解析兑换码 → Lua 校验 → 发 MQ 通知落库。
     *
     * @param code 兑换码
     */
    void exchangeCoupon(String code);

    /**
     * 分页查询我的优惠券。
     *
     * @param query 状态必填，按有效期结束时间倒序
     * @return 优惠券的分页结果
     */
    PageDTO<CouponVO> queryMyCouponPage(UserCouponQuery query);

    /**
     * 核销优惠券（下单成功时调用）：未使用且在有效期内的券置为已使用，并累加券模板的已使用数量。
     *
     * @param userCouponIds 用户券id集合
     */
    void writeOffCoupon(List<Long> userCouponIds);

    /**
     * 退还优惠券（订单取消/超时/退款时调用）：已使用的券退回为未使用（已过期则置为已过期），
     * 并回减券模板的已使用数量。
     *
     * @param userCouponIds 用户券id集合
     */
    void refundCoupon(List<Long> userCouponIds);

    /**
     * 查询优惠券规则描述（订单详情页展示"优惠明细"用）。
     *
     * @param userCouponIds 用户券id集合
     * @return 规则描述列表，如 {@code 满100减10}；查不到时返回空集合
     */
    List<String> queryDiscountRules(List<Long> userCouponIds);
}
