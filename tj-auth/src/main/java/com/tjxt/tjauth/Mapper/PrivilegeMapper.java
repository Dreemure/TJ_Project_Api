package com.tjxt.tjauth.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjauth.Entity.Privilege;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 * 权限表，包括菜单权限和访问路径权限 Mapper 接口
 * </p>
 */
@Mapper
public interface PrivilegeMapper extends BaseMapper<Privilege> {

    /**
     * 查询角色权限。
     *
     * @param roleId 角色ID
     * @return 权限列表
     */
    List<Privilege> listRolePrivileges(@Param("roleId") Long roleId);
}
