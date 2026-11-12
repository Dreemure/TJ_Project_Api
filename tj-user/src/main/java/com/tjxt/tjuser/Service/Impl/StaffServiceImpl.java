package com.tjxt.tjuser.Service.Impl;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjcommon.Utils.BeanUtils;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.StaffVO;
import com.tjxt.tjuser.Service.IStaffService;
import com.tjxt.tjuser.Service.IUserDetailService;
import com.tjxt.tjmicroservice.Cache.RoleCache;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 员工详情表 服务实现类
 * </p>
 */
@Service
@RequiredArgsConstructor
public class StaffServiceImpl implements IStaffService {

    private final IUserDetailService detailService;

    /** 角色缓存：依据 roleId 反查角色名称（底层走 AuthGrpcClient，带 Caffeine 缓存与降级） */
    private final RoleCache roleCache;

    @Override
    public PageDTO<StaffVO> queryStaffPage(UserPageQuery query) {
        // 1.搜索
        Page<UserDetail> p = detailService.queryUserDetailByPage(query, UserType.STAFF);
        // 2.处理vo
        return PageDTO.of(p, u -> {
            StaffVO v = BeanUtils.toBean(u, StaffVO.class);
            v.setRoleName(roleCache.getRoleName(u.getRoleId()));
            return v;
        });
    }
}
