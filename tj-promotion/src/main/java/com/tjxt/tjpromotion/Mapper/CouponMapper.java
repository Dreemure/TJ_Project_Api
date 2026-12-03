package com.tjxt.tjpromotion.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjpromotion.Entity.Coupon;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * <p>
 * 优惠券的规则信息 Mapper 接口
 * </p>
 * <p>
 * 只有两条"库存/使用量"的原子自增 SQL 需要手写：{@link #incrIssueNum} 直接写注解（单条 SQL），
 * {@link #incrUsedNum} 带 {@code IN} 遍历，写在 {@code resources/mapper/CouponMapper.xml}。
 * 这样发券/核销的并发安全由"带条件的 UPDATE"保证，不需要额外加锁。
 * </p>
 */
@Mapper
public interface CouponMapper extends BaseMapper<Coupon> {

    /**
     * 已发放数量 +1；只有 {@code issue_num < total_num} 时才更新成功（防超发）。
     *
     * @return 影响行数，0 表示库存不足
     * @param couponId 优惠券ID
     */
    @Update("UPDATE coupon SET issue_num = issue_num + 1 WHERE id = #{couponId} AND issue_num < total_num")
    int incrIssueNum(@Param("couponId") Long couponId);

    /**
     * 按实际核销量增减模板的已使用数量，并禁止结果变成负数。
     *
     * @param couponId 优惠券模板id
     * @param amount   增量，核销为正数，退券为负数
     * @return 影响行数
     */
    @Update("UPDATE coupon SET used_num = used_num + #{amount} "
            + "WHERE id = #{couponId} AND used_num + #{amount} >= 0")
    int incrUsedNum(@Param("couponId") Long couponId, @Param("amount") int amount);
}
