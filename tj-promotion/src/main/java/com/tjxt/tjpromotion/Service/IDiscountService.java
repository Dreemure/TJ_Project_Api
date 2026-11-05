package com.tjxt.tjpromotion.Service;

import com.tjxt.tjmicroservice.Model.Dto.Promotion.CouponDiscountDTO;
import com.tjxt.tjmicroservice.Model.Dto.Promotion.OrderCourseDTO;

import java.util.List;

/**
 * 按规则参数计算优惠并生成展示文案，输入使用 DiscountRuleDTO。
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
