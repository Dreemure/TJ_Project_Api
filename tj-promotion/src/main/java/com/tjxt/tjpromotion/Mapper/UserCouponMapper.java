package com.tjxt.tjpromotion.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.UserCoupon;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 * 用户领取优惠券的记录 Mapper 接口
 * </p>
 * <p>
 * 两个联表查询写在 {@code resources/mapper/UserCouponMapper.xml}：优惠计算链路要的是
 * "用户券 + 它对应的优惠券模板"的合并视图，其中 {@code uc.id AS creater} 是刻意为之 ——
 * 老项目把"用户券id"寄存在 {@code Coupon.creater} 字段里，优惠方案算出来后要用它回填
 * {@code CouponDiscountDTO.ids}（即用户券id）。这里保留这个约定，以免下游口径不一致。
 * </p>
 */
@Mapper
public interface UserCouponMapper extends BaseMapper<UserCoupon> {

    /**
     * 查询某用户所有"未使用"的用户券，并带上对应优惠券模板的折扣信息。
     *
     * @param userId 用户id
     * @return 优惠券模板列表（{@code creater} = 用户券id）
     */
    List<Coupon> queryMyCoupons(@Param("userId") Long userId);

    /**
     * 按用户券id集合查询对应优惠券模板（可限定用户券状态）。
     *
     * @param userCouponIds 用户券id集合
     * @param status        用户券状态
     * @return 优惠券模板列表（{@code creater} = 用户券id）
     */
    List<Coupon> queryCouponByUserCouponIds(@Param("userCouponIds") List<Long> userCouponIds,
                                            @Param("status") UserCouponStatus status);
}
