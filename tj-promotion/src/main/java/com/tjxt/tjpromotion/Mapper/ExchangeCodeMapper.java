package com.tjxt.tjpromotion.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjpromotion.Entity.ExchangeCode;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 兑换码 Mapper 接口
 * </p>
 * <p>只有单表增删改查，全部由 {@link BaseMapper} 提供。</p>
 */
@Mapper
public interface ExchangeCodeMapper extends BaseMapper<ExchangeCode> {

}
