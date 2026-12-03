package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.Privilege;
import com.tjxt.tjauth.Model.Dto.PrivilegeRoleDTO;
import com.tjxt.tjcommon.Model.Response.PageQuery;

import java.util.List;
import java.util.Set;

/**
 * <p>
 * 权限表，包括菜单权限和访问路径权限 服务类
 * </p>
 */
public interface IPrivilegeService extends IService<Privilege> {

    /**
     * 分页查询系统接口权限。
     *
     * @param pageQuery 分页和筛选条件
     * @return 权限的分页结果
     */
    Page<Privilege> listPrivilegesByPage(PageQuery pageQuery);

    /**
     * 保存权限。
     *
     * @param privilege 传入的权限
     */
    void savePrivilege(Privilege privilege);

    /**
     * 按指定 ID移除权限。
     *
     * @param id 权限 ID
     */
    void removePrivilegeById(Long id);

    /**
     * 查询拥有指定接口权限的角色。
     *
     * @return 权限角色列表
     */
    List<PrivilegeRoleDTO> listPrivilegeRoles();

    /**
     * 按角色ID查询权限。
     *
     * @param roleId 角色ID
     * @return 权限的 ID 集合
     */
    Set<Long> listPrivilegeByRoleId(Long roleId);

    /**
     * 更新指定角色的接口权限绑定。
     *
     * @param roleId 角色ID
     * @param privilegeIds 接口权限ID集合
     */
    void bindRolePrivileges(Long roleId, List<Long> privilegeIds);

    /**
     * 删除角色权限。
     *
     * @param roleId 角色ID
     * @param privilegeIds 接口权限ID集合
     */
    void deleteRolePrivileges(Long roleId, List<Long> privilegeIds);
}
