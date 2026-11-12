package com.tjxt.tjtrade.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjtrade.Entity.Cart;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 购物车条目信息（购物车中的课程）Mapper 接口
 * </p>
 * <p>只有单表增删改查，全部由 {@link BaseMapper} 提供；{@code resources/mapper/CartMapper.xml}
 * 只是把命名空间占位写出来，与老项目保持一致。</p>
 */
@Mapper
public interface CartMapper extends BaseMapper<Cart> {
}
