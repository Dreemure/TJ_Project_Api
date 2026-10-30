package com.tjxt.tjuser.Service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.spring.service.IService;
import com.tjxt.tjcommon.Enums.UserType;
import com.tjxt.tjuser.Entity.UserDetail;
import com.tjxt.tjuser.Model.Query.UserPageQuery;

import java.util.List;

/**
 * <p>
 * 教师详情表 服务类
 * </p>
 * <p>
 * 面向 {@code user_detail} 表，但 {@link #queryById} / {@link #queryByIds} 返回的是
 * {@code user LEFT JOIN user_detail} 的结果（手机号、用户名、账户状态来自 {@code user} 表），
 * 因此它同时也是"按用户id取完整用户信息"的唯一入口。
 * </p>
 */
public interface IUserDetailService extends IService<UserDetail> {

    /**
     * 按用户id查询用户详情（含 user 表的手机号/用户名/状态）。
     *
     * @param userId 用户id
     * @return 用户详情；不存在时返回 null
     */
    UserDetail queryById(Long userId);

    /**
     * 按用户id集合批量查询用户详情。
     *
     * @param ids 用户id集合
     * @return 用户详情集合
     */
    List<UserDetail> queryByIds(List<Long> ids);

    /**
     * 分页查询某一类用户（教师/学生/员工）。
     *
     * @param query 分页与筛选条件（状态、姓名、手机号）
     * @param type  用户类型，为 null 表示不限制类型
     * @return 分页结果，元素是 join 之后的用户详情
     */
    Page<UserDetail> queryUserDetailByPage(UserPageQuery query, UserType type);
}
