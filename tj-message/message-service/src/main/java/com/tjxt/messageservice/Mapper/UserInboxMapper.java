package com.tjxt.messageservice.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.messageservice.Entity.UserInbox;

/**
 * <p>
 * 用户通知记录 Mapper 接口
 * </p>
 */
public interface UserInboxMapper extends BaseMapper<UserInbox> {

    UserInbox queryLatestPublicNotice(Long userId);
}