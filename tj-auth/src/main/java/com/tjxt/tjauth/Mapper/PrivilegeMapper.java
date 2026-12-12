package com.tjxt.tjauth.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjauth.Entity.Privilege;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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

    /**
     * 查询角色拥有的权限码（方法级 @PreAuthorize 使用）。
     *
     * @param roleId 角色 ID
     * @return 权限码列表；未配置返回空列表
     */
    @Select("""
            SELECT DISTINCT p.code
            FROM role_privilege rp
            JOIN privilege p ON p.id = rp.privilege_id
            WHERE rp.role_id = #{roleId} AND p.code IS NOT NULL AND p.code <> ''
            """)
    List<String> selectCodesByRoleId(@Param("roleId") Long roleId);
}
