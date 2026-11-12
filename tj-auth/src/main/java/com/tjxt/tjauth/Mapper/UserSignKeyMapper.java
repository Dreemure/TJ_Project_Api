package com.tjxt.tjauth.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjauth.Entity.UserSignKey;
import org.apache.ibatis.annotations.Mapper;

/**
 * 请求签名公开密钥 Mapper。
 */
@Mapper
public interface UserSignKeyMapper extends BaseMapper<UserSignKey> {

}
