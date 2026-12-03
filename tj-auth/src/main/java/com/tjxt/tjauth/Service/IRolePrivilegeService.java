package com.tjxt.tjauth.Service;

import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjauth.Entity.RolePrivilege;

import java.util.List;

/**
 * <p>
 * 账户、角色关联表 服务类
 * </p>
 */
public interface IRolePrivilegeService extends IService<RolePrivilege> {

    /**
     * 按接口权限 ID 删除角色关联。
     *
     * @param id 角色权限 ID
     */
    void removeByPrivilegeId(Long id);

    /**
     * 按角色 ID 删除权限关联。
     *
     * @param id 角色权限 ID
     */
    void removeByRoleId(Long id);

    /**
     * 删除角色权限。
     *
     * @param roleId 角色ID
     * @param privilegeIds 接口权限ID集合
     */
    void deleteRolePrivileges(Long roleId, List<Long> privilegeIds);
}
