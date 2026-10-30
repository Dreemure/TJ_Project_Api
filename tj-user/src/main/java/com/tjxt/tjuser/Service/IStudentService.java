package com.tjxt.tjuser.Service;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjuser.Model.Dto.StudentFormDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.StudentPageVo;

/**
 * <p>
 * 学员详情表 服务类
 * </p>
 * <p>
 * 负责学员（{@code UserType.STUDENT}）的注册、改密与分页查询。
 * </p>
 */
public interface IStudentService {

    /**
     * 学员注册：新增用户账号 + 学员详情。
     *
     * @param studentFormDTO 注册表单（手机号、密码、验证码）
     */
    void saveStudent(StudentFormDTO studentFormDTO);

    /**
     * 学员通过手机号 + 验证码修改自己的密码。
     *
     * @param studentFormDTO 表单（手机号、新密码、验证码）
     */
    void updateMyPassword(StudentFormDTO studentFormDTO);

    /**
     * 分页查询学员信息。
     *
     * @param pageQuery 分页查询条件（状态、姓名、手机号）
     * @return 学员分页结果，含已报名课程数量
     */
    PageDTO<StudentPageVo> queryStudentPage(UserPageQuery pageQuery);
}
