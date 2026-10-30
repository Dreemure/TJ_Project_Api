package com.tjxt.tjuser.Controller;

import com.tjxt.tjcommon.Model.Dto.PageDTO;
import com.tjxt.tjuser.Model.Query.UserPageQuery;
import com.tjxt.tjuser.Model.Vo.StaffVO;
import com.tjxt.tjuser.Service.IStaffService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * <p>
 * 员工详情表 前端控制器
 * </p>
 * <p>
 * 只提供员工（{@code UserType.STAFF}）维度的分页查询，用户的增删改走 UserController。
 * </p>
 *
 * @author 虎哥
 * @since 2022-07-12
 */
@Tag(name = "员工管理接口", description = "员工管理相关接口")
@RestController
@RequestMapping("/v2/staffs")
@RequiredArgsConstructor
public class StaffController {

    private final IStaffService staffService;

    /**
     * 分页查询员工信息。
     *
     * @param pageQuery 分页查询条件（状态、姓名、手机号）
     * @return 员工分页结果
     */
    @Operation(summary = "分页查询员工信息")
    @GetMapping("/page")
    public PageDTO<StaffVO> queryStaffPage(UserPageQuery pageQuery) {
        return staffService.queryStaffPage(pageQuery);
    }
}
