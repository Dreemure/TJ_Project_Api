package com.tjxt.tjpromotion.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjpromotion.Entity.Coupon;
import com.tjxt.tjpromotion.Entity.UserCoupon;
import com.tjxt.tjpromotion.Enums.UserCouponStatus;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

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
     * 按用户、状态和有效期条件原子核销一张券。
     *
     * @return 1 表示本次成功核销，0 表示已被其他请求处理或不满足条件
     * @param id 用户优惠券 ID
     * @param userId 用户ID
     * @param now 用于计算日期边界的基准时间
     * @param unusedStatus 传入的unused状态
     * @param usedStatus 传入的已用状态
     * @param usedTime 传入的已用时间
     */
    @Update("UPDATE user_coupon "
            + "SET status = #{usedStatus}, used_time = #{usedTime} "
            + "WHERE id = #{id} AND user_id = #{userId} "
            + "AND status = #{unusedStatus} "
            + "AND term_begin_time <= #{now} AND term_end_time >= #{now}")
    int markUsedIfValid(@Param("id") Long id,
                        @Param("userId") Long userId,
                        @Param("now") java.time.LocalDateTime now,
                        @Param("unusedStatus") int unusedStatus,
                        @Param("usedStatus") int usedStatus,
                        @Param("usedTime") java.time.LocalDateTime usedTime);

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
