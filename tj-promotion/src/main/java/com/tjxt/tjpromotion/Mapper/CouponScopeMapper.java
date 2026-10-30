package com.tjxt.tjpromotion.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjpromotion.Entity.CouponScope;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 优惠券作用范围信息 Mapper 接口
 * </p>
 * <p>只有单表增删改查，全部由 {@link BaseMapper} 提供；查询走 Service 的 lambdaQuery。</p>
 */
@Mapper
public interface CouponScopeMapper extends BaseMapper<CouponScope> {

}
