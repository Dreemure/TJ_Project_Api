package com.tjxt.tjuser.Service.Impl;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.impl.ServiceImpl;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjcommon.Security.SensitiveFieldCrypto;
import com.tjxt.tjcommon.Utils.StringUtils;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Mapper.UserDetailMapper;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Service.IUserDetailService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * <p>
 * 教师详情表 服务实现类
 * </p>
 */
@Service
@RequiredArgsConstructor
public class UserDetailServiceImpl extends ServiceImpl<UserDetailMapper, UserDetail> implements IUserDetailService {

    private final SensitiveFieldCrypto fieldCrypto;

    @Override
    public UserDetail queryById(Long userId) {
        return getBaseMapper().queryById(userId);
    }

    @Override
    public List<UserDetail> queryByIds(List<Long> ids) {
        return getBaseMapper().queryByIds(ids);
    }

    @Override
    public Page<UserDetail> queryUserDetailByPage(UserPageQuery query, UserType type) {
        // 1.分页条件：默认按注册时间倒序
        Page<UserDetail> p = query.toMpPageDefaultSortByCreateTimeDesc();
        // 2.搜索条件：列名前缀必须与 XML 里的 join 别名一致
        //   u  = user 表（type / status / cell_phone）
        //   ud = user_detail 表（name）
        Integer status = query.getStatus();
        String name = query.getName();
        String phone = query.getPhone();
        QueryWrapper<UserDetail> wrapper = new QueryWrapper<>();
        wrapper
                .eq(type != null, "u.type", type)
                .eq(status != null, "u.status", status)
                .eq(StringUtils.isNotBlank(phone),
                        "u.cell_phone_hash", StringUtils.isNotBlank(phone)
                                ? fieldCrypto.blindIndex(phone) : null)
                .like(StringUtils.isNotBlank(name), "ud.name", name);
        // 3.查询：XML 用 ${ew.customSqlSegment} 把上面的条件直接拼到 join 之后
        return getBaseMapper().queryByPage(p, wrapper);
    }
}
