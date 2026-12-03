package com.tjxt.tjauth.Mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.tjxt.tjauth.Entity.Menu;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 * 权限表，包括菜单权限和访问路径权限 Mapper 接口
 * </p>
 */
@Mapper
public interface MenuMapper extends BaseMapper<Menu> {

    /**
     * 按角色查询菜单。
     *
     * @param roleIds 角色ID集合
     * @return 菜单列表
     */
    List<Menu> listByRoles(@Param("roleIds") List<Long> roleIds);
}

