package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.RoleMenu;

import java.util.List;

/**
 * <p>
 * 账户、角色关联表 服务类
 * </p>
 */
public interface IRoleMenuService extends IService<RoleMenu> {

    /**
     * 按角色 ID 删除菜单关联。
     *
     * @param id 角色菜单 ID
     */
    void removeByRoleId(Long id);

    /**
     * 删除角色菜单。
     *
     * @param roleId 角色ID
     * @param menuIds 菜单ID集合
     */
    void deleteRoleMenus(Long roleId, List<Long> menuIds);
}
