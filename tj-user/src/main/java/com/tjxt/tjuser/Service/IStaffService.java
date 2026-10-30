package com.tjxt.tjuser.Service;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.StaffVO;

/**
 * <p>
 * 员工详情表 服务类
 * </p>
 * <p>
 * 只负责员工（{@code UserType.STAFF}）维度的分页查询；用户主表与详情表的通用能力
 * 分别由 {@code IUserService}、{@code IUserDetailService} 提供。
 * </p>
 */
public interface IStaffService {

    /**
     * 分页查询员工信息。
     *
     * @param pageQuery 分页查询条件（状态、姓名、手机号）
     * @return 员工分页结果，含角色名称
     */
    PageDTO<StaffVO> queryStaffPage(UserPageQuery pageQuery);
}
