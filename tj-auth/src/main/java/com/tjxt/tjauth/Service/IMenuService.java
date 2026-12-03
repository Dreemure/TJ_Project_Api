package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.Menu;

import java.util.List;

/**
 * <p>
 * 权限表，包括菜单权限和访问路径权限 服务类
 * </p>
 */
public interface IMenuService extends IService<Menu> {

    /**
     * 读取当前用户所属角色允许展示的菜单。
     *
     * @return 菜单列表
     */
    List<Menu> listMenuByUser();

    /**
     * 保存菜单。
     *
     * @param menu 传入的菜单
     */
    void saveMenu(Menu menu);

    /**
     * 删除菜单。
     *
     * @param id 菜单 ID
     */
    void deleteMenu(Long id);

    /**
     * 更新指定角色与菜单的绑定。
     *
     * @param roleId 角色ID
     * @param menuIds 菜单ID集合
     */
    void bindRoleMenus(Long roleId, List<Long> menuIds);

    /**
     * 删除角色菜单。
     *
     * @param roleId 角色ID
     * @param menuIds 菜单ID集合
     */
    void deleteRoleMenus(Long roleId, List<Long> menuIds);
}
