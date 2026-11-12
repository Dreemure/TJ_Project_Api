package com.tjxt.tjuser.Mapper;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.tjxt.tjuser.Entity.UserDetail;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * <p>
 * 教师详情表 Mapper 接口
 * </p>
 * <p>三个自定义查询都在 UserDetailMapper.xml 里，共同点是
 * {@code user u LEFT JOIN user_detail ud ON u.id = ud.id}：
 * 手机号、用户名、账户状态来自 {@code user} 表，档案信息来自 {@code user_detail} 表，
 * 分别由 {@link UserDetail} 的普通字段与 {@code @TableField(exist = false)} 字段承接。</p>
 * <p>为什么用 LEFT JOIN 而不是 INNER JOIN：学员自助注册只写 {@code user} 表
 * （user_detail 由后续流程补写），若用 INNER JOIN，注册后立刻按 id 查询会"查不到人"。</p>
 */
@Mapper
public interface UserDetailMapper extends BaseMapper<UserDetail> {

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
     * @param ids 用户id集合，不能为空（为空会拼出非法的 in () ）
     * @return 用户详情集合
     */
    List<UserDetail> queryByIds(@Param("ids") List<Long> ids);

    /**
     * 分页查询用户详情，查询条件由调用方通过 wrapper 拼装。
     *
     * @param p       分页参数（页码、每页大小、排序）
     * @param wrapper 查询条件，XML 中以 {@code ${ew.customSqlSegment}} 直接拼到 SQL 尾部，
     *                因此方法参数必须用 {@link Param} 指定名字 {@code ew}
     * @return 分页结果
     */
    Page<UserDetail> queryByPage(Page<UserDetail> p, @Param("ew") QueryWrapper<UserDetail> wrapper);
}
