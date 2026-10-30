package com.tjxt.tjuser.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjuser.Entity.User;
import org.apache.ibatis.annotations.Mapper;

/**
 * <p>
 * 学员用户表 Mapper 接口
 * </p>
 * <p>账号表只有单表增删改查，全部由 {@link BaseMapper} 提供，不需要自定义 SQL，
 * 因此 {resources/mapper/UserMapper.xml} 只是把结果映射关系显式写出来，与 tj-auth 的写法一致。</p>
 */
@Mapper
public interface UserMapper extends BaseMapper<User> {

}
