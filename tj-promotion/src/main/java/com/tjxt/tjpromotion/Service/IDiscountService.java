package com.tjxt.tjpromotion.Service;

import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;

import java.util.List;

/**
 * 优惠计算服务。
 *
 * <p><b>与老项目的入参差异</b>：老 {@code IDiscountService} 的两个方法分别吃
 * {@code List<OrderCourseDTO>} 与 {@code OrderCouponDTO}，用户券是从 {@code UserContext} 里
 * 隐式取"我的所有券"。新契约 {@code PromotionService} 显式给
 * {@code userCouponIds + rules + courses}，因此这里统一成 3 参：
 * <ul>
 *   <li>{@code userCouponIds}：参与计算的用户券id；<b>为空时退化为老行为</b>——
 *       用 {@code UserContext} 取当前用户所有未使用券（结算页正是这种"我还不知道用哪张券"的场景）；</li>
 *   <li>{@code rules}：与用户券对应的规则串（老 {@code Discount#getRule} 的输出），
 *       用于"库里某张券查不到参数"时兜底，以及给规则串做契约校验；</li>
 *   <li>{@code courses}：订单课程列表（id/三级分类id/价格），是算"按课程优惠明细"的必要输入。</li>
 * </ul>
 * <b>谁说了算</b>：一张券"能不能参与"由数据库（user_coupon + coupon）决定，规则串只提供参数兜底，
 * 这样绝不会出现"已经用掉的券又被算进优惠"这种资金问题。</p>
 */
public interface IDiscountService {

    /**
     * 查找最优优惠方案（结算页：算出所有可用券组合里最优的那一个）。
     *
     * @param userCouponIds 用户券id集合，可为空（空=用当前登录用户的所有未使用券）
     * @param rules         优惠券规则串集合，可为空
     * @param courses       订单中的课程列表
     * @return 最优方案列表（按优惠金额降序）；没有可用方案时返回空集合
     */
    List<CouponDiscountDTO> findDiscountSolution(List<Long> userCouponIds, List<String> rules,
                                                List<OrderCourseDTO> courses);

    /**
     * 根据指定券方案计算订单优惠明细（下单时：只用调用方指定的这几张券）。
     *
     * @param userCouponIds 用户券id集合
     * @param rules         优惠券规则串集合，可为空
     * @param courses       订单中的课程列表
     * @return 优惠明细；券不可用（已使用/不在有效期/不满足门槛）时返回 null
     */
    CouponDiscountDTO queryDiscountDetailByOrder(List<Long> userCouponIds, List<String> rules,
                                                 List<OrderCourseDTO> courses);
}
