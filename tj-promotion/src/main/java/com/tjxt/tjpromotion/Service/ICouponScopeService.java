package com.tjxt.tjpromotion.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjpromotion.Entity.CouponScope;

/**
 * <p>
 * 优惠券作用范围信息 服务类
 * </p>
 * <p>只有单表增删改查，没有额外业务方法：范围在优惠计算里通过
 * {@code lambdaQuery().eq(CouponScope::getCouponId, ...)} 现查（老项目同款，未做缓存）。</p>
 */
public interface ICouponScopeService extends IService<CouponScope> {

}
