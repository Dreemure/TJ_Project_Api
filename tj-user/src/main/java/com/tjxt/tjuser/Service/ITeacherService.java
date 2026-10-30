package com.tjxt.tjuser.Service;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.TeacherPageVO;

/**
 * <p>
 * 教师详情表 服务类
 * </p>
 * <p>
 * 只负责教师（{@code UserType.TEACHER}）维度的分页查询。
 * </p>
 */
public interface ITeacherService {

    /**
     * 分页查询教师信息。
     *
     * @param pageQuery 分页查询条件（状态、姓名、手机号）
     * @return 教师分页结果，含课程数量与出题数量
     */
    PageDTO<TeacherPageVO> queryTeacherPage(UserPageQuery pageQuery);
}
