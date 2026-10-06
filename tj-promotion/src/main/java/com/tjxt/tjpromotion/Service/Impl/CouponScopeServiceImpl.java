package com.tjxt.tjpromotion.Service.Impl;

import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjpromotion.Entity.CouponScope;
import com.tjxt.tjpromotion.Mapper.CouponScopeMapper;
import com.tjxt.tjpromotion.Service.ICouponScopeService;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 优惠券作用范围信息 服务实现类
 * </p>
 * <p>没有额外逻辑，只用来给优惠计算提供 {@code lambdaQuery} 入口。</p>
 */
@Service
public class CouponScopeServiceImpl extends ServiceImpl<CouponScopeMapper, CouponScope> implements ICouponScopeService {
}
