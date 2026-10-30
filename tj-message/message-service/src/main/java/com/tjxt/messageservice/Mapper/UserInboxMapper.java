package com.tjxt.messageservice.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.messageservice.Entity.UserInbox;

/**
 * <p>
 * 用户通知记录 Mapper 接口
 * </p>
 *
 * <p>说明：原 {@code queryLatestPublicNotice(Long userId)} 声明在这里但没有对应的
 * XML（本模块 resources 下没有 mapper 目录）或注解 SQL，一旦被调用就是
 * {@code Invalid bound statement (not found)}；它唯一的调用点已经改成 Wrapper 查询
 * （见 {@code UserInboxServiceImpl#queryUserInBoxesPage}），故删除该空方法。
 * 本模块确实没有需要手写 SQL 的场景，保持"无 XML Mapper"即可。</p>
 */
public interface UserInboxMapper extends BaseMapper<UserInbox> {
}
