package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.Role;

import java.util.List;

/**
 * <p>
 * 角色表 服务类
 * </p>
 */
public interface IRoleService extends IService<Role> {

    /**
     * 检查是否存在角色。
     *
     * @param roleId 角色ID
     * @return 存在符合条件的记录时为 {@code true}
     */
    boolean exists(Long roleId);
    /**
     * 检查是否存在角色。
     *
     * @param roleIds 角色ID集合
     * @return 存在符合条件的记录时为 {@code true}
     */
    boolean exists(List<Long> roleIds);

    /**
     * 删除角色。
     *
     * @param id 角色 ID
     */
    void deleteRole(Long id);
}
